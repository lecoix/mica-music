#include "libusb_stream_engine.h"

#include <android/log.h>
#include <libusb.h>
#include <sys/resource.h>

#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstring>
#include <deque>
#include <memory>
#include <mutex>
#include <thread>
#include <vector>

#include "usb_frame_fifo.h"
#include "usb_output_service_seam.h"
#include "usb_source_frame_clock.h"
#include "usb_tail_padding.h"

namespace {

constexpr const char* kTag = "SylvakruUsbExclusive";
constexpr int kPacketsPerTransfer = 16;
constexpr int kOutputTransferCount = 16;
constexpr int kActiveOutputTransferTarget = 15;
constexpr int kFeedbackTransferCount = 4;
constexpr int kProducerWaitMs = 1000;
constexpr int kFlushWaitMs = 2000;

std::string libusbError(const char* action, int result) {
    return std::string(action) + " failed: " + libusb_error_name(result);
}

}  // namespace

struct LibusbStreamEngine::Impl {
    struct SourceSpan {
        long long timeline_generation = 0;
        long long frames = 0;
    };

    struct Slot {
        Impl* owner = nullptr;
        libusb_transfer* transfer = nullptr;
        std::vector<uint8_t> buffer;
        bool feedback = false;
        bool active = false;
        long long generation = 0;
        int requested_bytes = 0;
        std::vector<SourceSpan> source_spans;
    };

    mutable std::mutex mutex;
    std::mutex usb_action_mutex;
    UsbOutputServiceSeam output_service_seam;
    std::condition_variable fifo_changed;
    std::condition_variable state_changed;
    libusb_context* context = nullptr;
    libusb_device_handle* handle = nullptr;
    std::thread event_thread;
    bool event_thread_started = false;
    bool stopping = false;
    bool closed = false;
    bool configured = false;
    bool activated = false;
    bool flushing = false;
    bool failed = false;
    long long generation = 0;
    int output_endpoint = 0;
    int output_max_packet_size = 0;
    int feedback_endpoint = 0;
    int feedback_packet_size = 0;
    int sample_rate = 0;
    int packets_per_second = 0;
    int bytes_per_frame = 0;
    long long nominal_remainder = 0;
    long long feedback_remainder_q16 = 0;
    std::atomic<int> feedback_q16{0};
    UsbFrameFifo fifo;
    std::deque<SourceSpan> fifo_source_spans;
    UsbSourceFrameClock source_frame_clock;
    std::vector<std::unique_ptr<Slot>> output_slots;
    std::vector<std::unique_ptr<Slot>> feedback_slots;
    std::string last_error;
    long long submitted_bytes = 0;
    long long submitted_transfers = 0;
    long long submitted_packets = 0;
    long long underruns = 0;
    int active_output = 0;
    int active_feedback = 0;
    bool tail_padding_reserved = false;
    long long tail_padding_generation = 0;
    long long tail_padding_target_frames = 0;

    static void transferCallback(libusb_transfer* transfer) {
        auto* slot = static_cast<Slot*>(transfer->user_data);
        if (slot == nullptr || slot->owner == nullptr) return;
        slot->owner->onTransferComplete(*slot);
    }

    int nextPacketFramesLocked() {
        const int feedback = feedback_q16.load(std::memory_order_relaxed);
        const long long nominal_q16 =
            (static_cast<long long>(sample_rate) << 16) / packets_per_second;
        if (feedback > nominal_q16 - nominal_q16 / 8 &&
            feedback < nominal_q16 + nominal_q16 / 2) {
            feedback_remainder_q16 += feedback;
            const int frames = static_cast<int>(feedback_remainder_q16 >> 16);
            feedback_remainder_q16 &= 0xffff;
            if (frames > 0) return frames;
        }
        nominal_remainder += sample_rate;
        const int frames = static_cast<int>(nominal_remainder / packets_per_second);
        nominal_remainder %= packets_per_second;
        return std::max(1, frames);
    }

    bool prepareOutputLocked(Slot& slot) {
        std::array<int, kPacketsPerTransfer> lengths{};
        int total = 0;
        const long long saved_nominal = nominal_remainder;
        const long long saved_feedback = feedback_remainder_q16;
        for (int index = 0; index < kPacketsPerTransfer; ++index) {
            const int length = nextPacketFramesLocked() * bytes_per_frame;
            if (length <= 0 || length > output_max_packet_size) {
                last_error = "Computed USB packet exceeds endpoint max packet size.";
                failed = true;
                nominal_remainder = saved_nominal;
                feedback_remainder_q16 = saved_feedback;
                return false;
            }
            lengths[index] = length;
            total += length;
        }
        if (fifo.size() < static_cast<std::size_t>(total)) {
            nominal_remainder = saved_nominal;
            feedback_remainder_q16 = saved_feedback;
            return false;
        }
        if (!fifo.read(slot.buffer.data(), static_cast<std::size_t>(total))) {
            nominal_remainder = saved_nominal;
            feedback_remainder_q16 = saved_feedback;
            last_error = "USB frame FIFO read failed.";
            failed = true;
            return false;
        }
        slot.source_spans.clear();
        long long remaining_frames = total / bytes_per_frame;
        while (remaining_frames > 0 && !fifo_source_spans.empty()) {
            SourceSpan& front = fifo_source_spans.front();
            const long long taken = std::min(remaining_frames, front.frames);
            if (taken > 0 && front.timeline_generation > 0) {
                if (!slot.source_spans.empty() &&
                    slot.source_spans.back().timeline_generation == front.timeline_generation) {
                    slot.source_spans.back().frames += taken;
                } else {
                    slot.source_spans.push_back({front.timeline_generation, taken});
                }
            }
            front.frames -= taken;
            remaining_frames -= taken;
            if (front.frames == 0) fifo_source_spans.pop_front();
        }
        if (remaining_frames != 0) {
            last_error = "USB source provenance FIFO diverged from the frame FIFO.";
            failed = true;
            return false;
        }
        libusb_fill_iso_transfer(
            slot.transfer,
            handle,
            static_cast<unsigned char>(output_endpoint),
            slot.buffer.data(),
            total,
            kPacketsPerTransfer,
            transferCallback,
            &slot,
            1000);
        for (int index = 0; index < kPacketsPerTransfer; ++index) {
            slot.transfer->iso_packet_desc[index].length = lengths[index];
        }
        slot.requested_bytes = total;
        slot.generation = generation;
        fifo_changed.notify_all();
        return true;
    }

    bool submitPrepared(Slot& slot, long long expected_generation) {
        return UsbActionLockOrder::runSerialized(
            usb_action_mutex,
            mutex,
            [&]() {
                if (stopping || closed || failed || flushing || !activated || slot.active ||
                    slot.transfer == nullptr ||
                    generation != expected_generation || slot.generation != expected_generation) {
                    return false;
                }
                slot.active = true;
                ++active_output;
                return true;
            },
            [&](bool ready) {
                if (!ready) return false;
                const int result = libusb_submit_transfer(slot.transfer);
                if (result == LIBUSB_SUCCESS) {
                    std::lock_guard<std::mutex> lock(mutex);
                    submitted_bytes += slot.requested_bytes;
                    ++submitted_transfers;
                    submitted_packets += kPacketsPerTransfer;
                    return true;
                }
                std::lock_guard<std::mutex> lock(mutex);
                slot.active = false;
                --active_output;
                failed = true;
                last_error = libusbError("libusb_submit_transfer output", result);
                state_changed.notify_all();
                fifo_changed.notify_all();
                return false;
            });
    }

    bool submitFeedback(Slot& slot, long long expected_generation = -1) {
        return UsbActionLockOrder::runSerialized(
            usb_action_mutex,
            mutex,
            [&]() {
                if (stopping || closed || failed || !activated || slot.active ||
                    slot.transfer == nullptr ||
                    (expected_generation > 0 && generation != expected_generation)) {
                    return false;
                }
                std::memset(slot.buffer.data(), 0, slot.buffer.size());
                libusb_fill_iso_transfer(
                    slot.transfer,
                    handle,
                    static_cast<unsigned char>(feedback_endpoint),
                    slot.buffer.data(),
                    static_cast<int>(slot.buffer.size()),
                    1,
                    transferCallback,
                    &slot,
                    1000);
                libusb_set_iso_packet_lengths(
                    slot.transfer,
                    static_cast<unsigned int>(slot.buffer.size()));
                slot.generation = generation;
                slot.active = true;
                ++active_feedback;
                return true;
            },
            [&](bool ready) {
                if (!ready) return false;
                const int result = libusb_submit_transfer(slot.transfer);
                if (result == LIBUSB_SUCCESS) return true;
                std::lock_guard<std::mutex> lock(mutex);
                slot.active = false;
                --active_feedback;
                failed = true;
                last_error = libusbError("libusb_submit_transfer feedback", result);
                state_changed.notify_all();
                return false;
            });
    }

    void onTransferComplete(Slot& slot) {
        bool resubmit_feedback = false;
        {
            std::lock_guard<std::mutex> lock(mutex);
            if (!slot.active) return;
            slot.active = false;
            if (slot.feedback) {
                --active_feedback;
                if (slot.transfer->status == LIBUSB_TRANSFER_COMPLETED &&
                    slot.transfer->iso_packet_desc[0].status == LIBUSB_TRANSFER_COMPLETED) {
                    const int actual = std::min<int>(
                        slot.transfer->iso_packet_desc[0].actual_length,
                        static_cast<int>(slot.buffer.size()));
                    if (actual >= 3) {
                        int raw = 0;
                        for (int index = 0; index < std::min(actual, 4); ++index) {
                            raw |= static_cast<int>(slot.buffer[index]) << (index * 8);
                        }
                        const int q16 = actual >= 4 ? raw : raw << 2;
                        feedback_q16.store(q16, std::memory_order_relaxed);
                    }
                }
                resubmit_feedback = !stopping && !failed && activated;
            } else {
                --active_output;
                if (slot.transfer->status == LIBUSB_TRANSFER_COMPLETED) {
                    for (const SourceSpan& span : slot.source_spans) {
                        source_frame_clock.complete(span.timeline_generation, span.frames);
                    }
                }
                slot.source_spans.clear();
                if (slot.transfer->status != LIBUSB_TRANSFER_COMPLETED &&
                    slot.transfer->status != LIBUSB_TRANSFER_CANCELLED) {
                    failed = true;
                    last_error = std::string("libusb output completion failed: status=") +
                        std::to_string(slot.transfer->status);
                }
            }
            state_changed.notify_all();
            fifo_changed.notify_all();
        }
        if (resubmit_feedback) submitFeedback(slot);
    }

    void serviceOutput() {
        output_service_seam.run([&]() {
            while (true) {
                Slot* candidate = nullptr;
                long long expected_generation = 0;
                {
                    std::lock_guard<std::mutex> lock(mutex);
                    if (stopping || failed || flushing || !activated || tail_padding_reserved ||
                        active_output >= kActiveOutputTransferTarget) return;
                    for (const auto& owned : output_slots) {
                        if (!owned->active) {
                            candidate = owned.get();
                            break;
                        }
                    }
                    if (candidate == nullptr || !prepareOutputLocked(*candidate)) {
                        if (!failed && active_output == 0) ++underruns;
                        return;
                    }
                    expected_generation = generation;
                }
                if (!submitPrepared(*candidate, expected_generation)) return;
            }
        });
    }

    void eventLoop() {
        const int priority_result = setpriority(PRIO_PROCESS, 0, -19);
        __android_log_print(
            ANDROID_LOG_INFO,
            kTag,
            "libusb event thread started outputTransfers=%d activeTarget=%d packetsPerTransfer=%d priorityResult=%d",
            kOutputTransferCount,
            kActiveOutputTransferTarget,
            kPacketsPerTransfer,
            priority_result);
        while (true) {
            serviceOutput();
            timeval timeout{0, 5000};
            const int result = libusb_handle_events_timeout_completed(context, &timeout, nullptr);
            if (result != LIBUSB_SUCCESS && result != LIBUSB_ERROR_INTERRUPTED) {
                std::lock_guard<std::mutex> lock(mutex);
                if (!stopping) {
                    failed = true;
                    last_error = libusbError("libusb_handle_events", result);
                }
            }
            std::lock_guard<std::mutex> lock(mutex);
            if (stopping && active_output == 0 && active_feedback == 0) break;
        }
        __android_log_print(ANDROID_LOG_INFO, kTag, "libusb event thread stopped");
    }
};

LibusbStreamEngine::~LibusbStreamEngine() {
    close();
}

bool LibusbStreamEngine::open(
    int fd,
    int output_endpoint,
    int output_max_packet_size,
    int feedback_endpoint,
    int feedback_packet_size,
    long long generation,
    std::string* error) {
    close();
    auto impl = std::make_shared<Impl>();
    const auto release_allocated_transfers = [&]() {
        for (const auto& slot : impl->output_slots) {
            if (slot->transfer != nullptr) libusb_free_transfer(slot->transfer);
        }
        for (const auto& slot : impl->feedback_slots) {
            if (slot->transfer != nullptr) libusb_free_transfer(slot->transfer);
        }
        impl->output_slots.clear();
        impl->feedback_slots.clear();
    };
    impl->generation = generation;
    impl->output_endpoint = output_endpoint;
    impl->output_max_packet_size = output_max_packet_size;
    impl->feedback_endpoint = feedback_endpoint;
    impl->feedback_packet_size = std::min(4, std::max(3, feedback_packet_size));
    int result = libusb_set_option(nullptr, LIBUSB_OPTION_NO_DEVICE_DISCOVERY, nullptr);
    if (result != LIBUSB_SUCCESS) {
        if (error) *error = libusbError("libusb_set_option NO_DEVICE_DISCOVERY", result);
        return false;
    }
    result = libusb_init(&impl->context);
    if (result != LIBUSB_SUCCESS) {
        if (error) *error = libusbError("libusb_init", result);
        return false;
    }
    result = libusb_wrap_sys_device(impl->context, static_cast<intptr_t>(fd), &impl->handle);
    if (result != LIBUSB_SUCCESS || impl->handle == nullptr) {
        if (error) *error = libusbError("libusb_wrap_sys_device", result);
        libusb_exit(impl->context);
        return false;
    }
    for (int index = 0; index < kOutputTransferCount; ++index) {
        auto slot = std::make_unique<Impl::Slot>();
        slot->owner = impl.get();
        slot->buffer.resize(output_max_packet_size * kPacketsPerTransfer);
        slot->transfer = libusb_alloc_transfer(kPacketsPerTransfer);
        if (slot->transfer == nullptr) {
            if (error) *error = "libusb_alloc_transfer output failed.";
            release_allocated_transfers();
            libusb_close(impl->handle);
            libusb_exit(impl->context);
            return false;
        }
        impl->output_slots.push_back(std::move(slot));
    }
    if (feedback_endpoint != 0 && feedback_packet_size > 0) {
        for (int index = 0; index < kFeedbackTransferCount; ++index) {
            auto slot = std::make_unique<Impl::Slot>();
            slot->owner = impl.get();
            slot->feedback = true;
            slot->buffer.resize(impl->feedback_packet_size);
            slot->transfer = libusb_alloc_transfer(1);
            if (slot->transfer == nullptr) {
                if (error) *error = "libusb_alloc_transfer feedback failed.";
                release_allocated_transfers();
                libusb_close(impl->handle);
                libusb_exit(impl->context);
                return false;
            }
            impl->feedback_slots.push_back(std::move(slot));
        }
    }
    impl->event_thread_started = true;
    impl->event_thread = std::thread([raw = impl.get()]() { raw->eventLoop(); });
    impl_handle_.store(std::move(impl));
    return true;
}

bool LibusbStreamEngine::configure(
    int sample_rate,
    int packets_per_second,
    int bytes_per_frame,
    int target_buffer_ms,
    long long generation,
    std::string* error) {
    const std::shared_ptr<Impl> impl = impl_handle_.load();
    if (!impl) {
        if (error) *error = "libusb stream is not open.";
        return false;
    }
    std::lock_guard<std::mutex> lock(impl->mutex);
    if (impl->generation != generation || impl->stopping || impl->closed) {
        if (error) *error = "USB exclusive generation is stale.";
        return false;
    }
    if (sample_rate <= 0 || packets_per_second <= 0 || bytes_per_frame <= 0) {
        if (error) *error = "USB stream configuration is invalid.";
        return false;
    }
    const long long capacity_frames = std::max<long long>(
        sample_rate / 20,
        (static_cast<long long>(sample_rate) * target_buffer_ms + 999) / 1000);
    const long long capacity_bytes = capacity_frames * bytes_per_frame;
    if (capacity_bytes <= 0 || capacity_bytes > 64LL * 1024LL * 1024LL) {
        if (error) *error = "USB stream FIFO capacity is invalid.";
        return false;
    }
    impl->sample_rate = sample_rate;
    impl->packets_per_second = packets_per_second;
    impl->bytes_per_frame = bytes_per_frame;
    impl->fifo.reset(static_cast<std::size_t>(capacity_bytes), bytes_per_frame);
    impl->fifo_source_spans.clear();
    impl->source_frame_clock.reset();
    impl->source_frame_clock.beginTimeline();
    impl->nominal_remainder = 0;
    impl->feedback_remainder_q16 = 0;
    impl->tail_padding_reserved = false;
    impl->tail_padding_generation = 0;
    impl->tail_padding_target_frames = 0;
    impl->configured = true;
    return true;
}

bool LibusbStreamEngine::activate(long long generation, std::string* error) {
    const std::shared_ptr<Impl> impl = impl_handle_.load();
    if (!impl) {
        if (error) *error = "libusb stream is not open.";
        return false;
    }
    {
        std::lock_guard<std::mutex> lock(impl->mutex);
        if (impl->generation != generation || !impl->configured || impl->stopping || impl->closed) {
            if (error) *error = "USB stream activation is stale or unconfigured.";
            return false;
        }
        impl->activated = true;
    }
    for (const auto& slot : impl->feedback_slots) impl->submitFeedback(*slot, generation);
    impl->serviceOutput();
    int active_output_transfers = 0;
    {
        std::lock_guard<std::mutex> lock(impl->mutex);
        active_output_transfers = impl->active_output;
    }
    if (active_output_transfers <= 0) {
        if (error) *error = "USB stream activation has insufficient FIFO prefill.";
        return false;
    }
    return true;
}

bool LibusbStreamEngine::enqueue(
    const uint8_t* data,
    int length,
    long long generation,
    long long source_timeline_generation,
    std::string* error) {
    const std::shared_ptr<Impl> impl = impl_handle_.load();
    if (!impl || data == nullptr || length <= 0) return true;
    int offset = 0;
    std::unique_lock<std::mutex> lock(impl->mutex);
    while (offset < length) {
        if (impl->generation != generation || impl->stopping || impl->closed || impl->failed) {
            if (error) *error = impl->failed ? impl->last_error : "USB exclusive generation is stale.";
            return false;
        }
        if (source_timeline_generation > 0 &&
            source_timeline_generation != impl->source_frame_clock.timelineGeneration()) {
            if (error) *error = "USB source timeline generation is stale.";
            return false;
        }
        if (length % impl->bytes_per_frame != 0) {
            if (error) *error = "USB frame write is not frame aligned.";
            return false;
        }
        const int available = static_cast<int>(impl->fifo.available());
        const int remaining = length - offset;
        const int writable = std::min(remaining, available) / impl->bytes_per_frame * impl->bytes_per_frame;
        if (writable > 0) {
            impl->fifo.write(data + offset, static_cast<std::size_t>(writable));
            const long long written_frames = writable / impl->bytes_per_frame;
            if (!impl->fifo_source_spans.empty() &&
                impl->fifo_source_spans.back().timeline_generation == source_timeline_generation) {
                impl->fifo_source_spans.back().frames += written_frames;
            } else {
                impl->fifo_source_spans.push_back({source_timeline_generation, written_frames});
            }
            offset += writable;
            lock.unlock();
            impl->serviceOutput();
            lock.lock();
            continue;
        }
        const bool ready = impl->fifo_changed.wait_for(
            lock,
            std::chrono::milliseconds(kProducerWaitMs),
            [&]() {
                return impl->fifo.available() >= static_cast<std::size_t>(impl->bytes_per_frame) ||
                    impl->generation != generation || impl->stopping || impl->closed || impl->failed;
            });
        if (!ready) {
            if (error) *error = "USB exclusive frame FIFO stalled for 1000 ms.";
            return false;
        }
    }
    return true;
}

long long LibusbStreamEngine::beginSourceTimeline(long long generation, std::string* error) {
    const std::shared_ptr<Impl> impl = impl_handle_.load();
    if (!impl) {
        if (error) *error = "libusb stream is not open.";
        return -1;
    }
    std::lock_guard<std::mutex> lock(impl->mutex);
    if (impl->generation != generation || impl->stopping || impl->closed || impl->failed) {
        if (error) *error = impl->failed ? impl->last_error : "USB exclusive generation is stale.";
        return -1;
    }
    return impl->source_frame_clock.beginTimeline();
}

long long LibusbStreamEngine::consumedSourceFrames(
    long long generation,
    long long source_timeline_generation) const {
    const std::shared_ptr<Impl> impl = impl_handle_.load();
    if (!impl) return -1;
    std::lock_guard<std::mutex> lock(impl->mutex);
    if (impl->generation != generation || impl->stopping || impl->closed || impl->failed ||
        impl->source_frame_clock.timelineGeneration() != source_timeline_generation) return -1;
    return impl->source_frame_clock.completedFrames();
}

int LibusbStreamEngine::reserveTailPaddingFrames(long long generation, std::string* error) {
    const std::shared_ptr<Impl> impl = impl_handle_.load();
    if (!impl) {
        if (error) *error = "libusb stream is not open.";
        return -2;
    }
    return impl->output_service_seam.run([&]() {
        std::lock_guard<std::mutex> lock(impl->mutex);
        if (impl->generation != generation || impl->stopping || impl->closed || impl->failed ||
            !impl->configured || !impl->activated) {
            if (error) {
                *error = impl->failed ? impl->last_error : "USB exclusive generation is stale.";
            }
            return -2;
        }
        if (impl->tail_padding_reserved) {
            if (error) *error = "USB output tail padding is already reserved.";
            return -2;
        }
        if (impl->active_output > 0) return -1;

        const long long fifo_frames =
            static_cast<long long>(impl->fifo.size()) / impl->bytes_per_frame;
        if (fifo_frames == 0) return 0;

        const long long saved_nominal = impl->nominal_remainder;
        const long long saved_feedback = impl->feedback_remainder_q16;
        int transfer_frames = 0;
        for (int index = 0; index < kPacketsPerTransfer; ++index) {
            transfer_frames += impl->nextPacketFramesLocked();
        }
        impl->nominal_remainder = saved_nominal;
        impl->feedback_remainder_q16 = saved_feedback;

        const int padding_frames = usbTailPaddingFrames(fifo_frames, transfer_frames);
        if (padding_frames < 0) return -1;
        if (padding_frames == 0) return 0;
        impl->tail_padding_reserved = true;
        impl->tail_padding_generation = generation;
        impl->tail_padding_target_frames = transfer_frames;
        return padding_frames;
    });
}

bool LibusbStreamEngine::commitTailPadding(long long generation, std::string* error) {
    const std::shared_ptr<Impl> impl = impl_handle_.load();
    if (!impl) {
        if (error) *error = "libusb stream is not open.";
        return false;
    }
    const bool committed = impl->output_service_seam.run([&]() {
        std::lock_guard<std::mutex> lock(impl->mutex);
        if (impl->generation != generation || impl->stopping || impl->closed || impl->failed ||
            !impl->tail_padding_reserved || impl->tail_padding_generation != generation) {
            if (error) {
                *error = impl->failed ? impl->last_error :
                    "USB output tail padding reservation is stale.";
            }
            return false;
        }
        const long long fifo_frames =
            static_cast<long long>(impl->fifo.size()) / impl->bytes_per_frame;
        if (fifo_frames != impl->tail_padding_target_frames) {
            if (error) *error = "USB output tail padding did not complete exactly one transfer.";
            return false;
        }
        impl->tail_padding_reserved = false;
        impl->tail_padding_generation = 0;
        impl->tail_padding_target_frames = 0;
        return true;
    });
    if (committed) impl->serviceOutput();
    return committed;
}

bool LibusbStreamEngine::flush(long long next_generation, std::string* error) {
    const std::shared_ptr<Impl> impl = impl_handle_.load();
    if (!impl) return true;
    struct FlushCancelPlan {
        bool proceed = false;
        std::vector<libusb_transfer*> to_cancel;
    };
    const bool cancelled = UsbActionLockOrder::runSerialized(
        impl->usb_action_mutex,
        impl->mutex,
        [&]() {
            FlushCancelPlan plan;
            if (impl->stopping || impl->closed) return plan;
            plan.proceed = true;
            impl->generation = next_generation;
            impl->flushing = true;
            impl->fifo.clear();
            impl->fifo_source_spans.clear();
            impl->source_frame_clock.beginTimeline();
            impl->nominal_remainder = 0;
            impl->feedback_remainder_q16 = 0;
            impl->tail_padding_reserved = false;
            impl->tail_padding_generation = 0;
            impl->tail_padding_target_frames = 0;
            for (const auto& slot : impl->output_slots) {
                if (slot->active && slot->transfer != nullptr) {
                    plan.to_cancel.push_back(slot->transfer);
                }
            }
            impl->fifo_changed.notify_all();
            return plan;
        },
        [&](FlushCancelPlan plan) {
            if (!plan.proceed) return false;
            for (auto* transfer : plan.to_cancel) libusb_cancel_transfer(transfer);
            return true;
        });
    if (!cancelled) {
        if (error) *error = "libusb stream is closing.";
        return false;
    }
    std::unique_lock<std::mutex> lock(impl->mutex);
    const bool drained = impl->state_changed.wait_for(
        lock,
        std::chrono::milliseconds(kFlushWaitMs),
        [&]() { return impl->active_output == 0 || impl->stopping || impl->closed; });
    impl->flushing = false;
    if (!drained) {
        if (error) *error = "libusb output flush timed out.";
        return false;
    }
    return true;
}

void LibusbStreamEngine::invalidate(long long generation) {
    const std::shared_ptr<Impl> impl = impl_handle_.load();
    if (!impl) return;
    UsbActionLockOrder::runSerialized(
        impl->usb_action_mutex,
        impl->mutex,
        [&]() {
            std::vector<libusb_transfer*> to_cancel;
            if (impl->stopping || impl->closed || generation <= impl->generation) return to_cancel;
            impl->generation = generation;
            impl->activated = false;
            impl->fifo.clear();
            impl->fifo_source_spans.clear();
            impl->source_frame_clock.beginTimeline();
            impl->tail_padding_reserved = false;
            impl->tail_padding_generation = 0;
            impl->tail_padding_target_frames = 0;
            for (const auto& slot : impl->output_slots) {
                if (slot->active && slot->transfer != nullptr) to_cancel.push_back(slot->transfer);
            }
            for (const auto& slot : impl->feedback_slots) {
                if (slot->active && slot->transfer != nullptr) to_cancel.push_back(slot->transfer);
            }
            impl->fifo_changed.notify_all();
            impl->state_changed.notify_all();
            return to_cancel;
        },
        [&](std::vector<libusb_transfer*> to_cancel) {
            for (auto* transfer : to_cancel) libusb_cancel_transfer(transfer);
            return 0;
        });
}

void LibusbStreamEngine::close() {
    std::shared_ptr<Impl> impl = impl_handle_.detach();
    if (!impl) return;
    UsbActionLockOrder::runSerialized(
        impl->usb_action_mutex,
        impl->mutex,
        [&]() {
            std::vector<libusb_transfer*> to_cancel;
            impl->stopping = true;
            impl->activated = false;
            impl->fifo.clear();
            impl->fifo_source_spans.clear();
            for (const auto& slot : impl->output_slots) {
                if (slot->active && slot->transfer != nullptr) to_cancel.push_back(slot->transfer);
            }
            for (const auto& slot : impl->feedback_slots) {
                if (slot->active && slot->transfer != nullptr) to_cancel.push_back(slot->transfer);
            }
            impl->fifo_changed.notify_all();
            impl->state_changed.notify_all();
            return to_cancel;
        },
        [&](std::vector<libusb_transfer*> to_cancel) {
            for (auto* transfer : to_cancel) libusb_cancel_transfer(transfer);
            return 0;
        });
    if (impl->event_thread.joinable()) impl->event_thread.join();
    UsbActionLockOrder::runSerialized(
        impl->usb_action_mutex,
        impl->mutex,
        [&]() {
            impl->closed = true;
            impl->fifo_changed.notify_all();
            impl->state_changed.notify_all();
            return 0;
        },
        [&](int) {
            for (const auto& slot : impl->output_slots) {
                if (slot->transfer != nullptr) {
                    libusb_free_transfer(slot->transfer);
                    slot->transfer = nullptr;
                }
            }
            for (const auto& slot : impl->feedback_slots) {
                if (slot->transfer != nullptr) {
                    libusb_free_transfer(slot->transfer);
                    slot->transfer = nullptr;
                }
            }
            if (impl->handle != nullptr) {
                libusb_close(impl->handle);
                impl->handle = nullptr;
            }
            if (impl->context != nullptr) {
                libusb_exit(impl->context);
                impl->context = nullptr;
            }
            return 0;
        });
}

int LibusbStreamEngine::feedbackFramesPerPacketQ16() const {
    const std::shared_ptr<Impl> impl = impl_handle_.load();
    return !impl ? 0 : impl->feedback_q16.load(std::memory_order_relaxed);
}

LibusbStreamTelemetry LibusbStreamEngine::telemetry() const {
    LibusbStreamTelemetry result;
    const std::shared_ptr<Impl> impl = impl_handle_.load();
    if (!impl) return result;
    std::lock_guard<std::mutex> lock(impl->mutex);
    result.fifo_bytes = static_cast<long long>(impl->fifo.size());
    result.fifo_capacity_bytes = static_cast<long long>(impl->fifo.capacity());
    result.submitted_bytes = impl->submitted_bytes;
    result.submitted_transfers = impl->submitted_transfers;
    result.submitted_packets = impl->submitted_packets;
    result.underruns = impl->underruns;
    result.active_output_transfers = impl->active_output;
    if (impl->bytes_per_frame > 0 && impl->sample_rate > 0) {
        const long long fifo_frames = result.fifo_bytes / impl->bytes_per_frame;
        result.buffered_packets =
            (fifo_frames * impl->packets_per_second + impl->sample_rate - 1) /
            impl->sample_rate;
    }
    return result;
}

std::string LibusbStreamEngine::lastError() const {
    const std::shared_ptr<Impl> impl = impl_handle_.load();
    if (!impl) return {};
    std::lock_guard<std::mutex> lock(impl->mutex);
    return impl->last_error;
}
