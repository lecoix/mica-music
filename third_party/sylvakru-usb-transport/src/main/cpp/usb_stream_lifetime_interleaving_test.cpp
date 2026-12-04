#include "usb_stream_lifetime_gate.h"

#include <atomic>
#include <cassert>
#include <chrono>
#include <condition_variable>
#include <iostream>
#include <memory>
#include <mutex>
#include <thread>
#include <vector>

namespace {

struct FakeTransfer {
    explicit FakeTransfer(int transfer_id) : id(transfer_id) {}
    int id = 0;
    std::atomic<bool> freed{false};
};

struct FakeStreamState {
    std::mutex usb_action_mutex;
    std::mutex mutex;
    bool stopping = false;
    bool closed = false;
    bool activated = true;
    bool failed = false;
    long long generation = 1;
    int active_feedback = 0;
    bool output_active = true;
    bool feedback_active = false;
    std::unique_ptr<FakeTransfer> output_transfer = std::make_unique<FakeTransfer>(1);
    std::unique_ptr<FakeTransfer> feedback_transfer = std::make_unique<FakeTransfer>(2);

    std::atomic<int> cancel_calls{0};
    std::atomic<int> cancel_on_freed{0};
    std::atomic<int> submit_feedback_calls{0};
    std::atomic<int> submit_on_freed_or_inactive{0};
};

struct BarrierSignal {
    std::mutex mutex;
    std::condition_variable cv;
    bool flag = false;

    void signal() {
        {
            std::lock_guard<std::mutex> lock(mutex);
            flag = true;
        }
        cv.notify_all();
    }

    void wait() {
        std::unique_lock<std::mutex> lock(mutex);
        cv.wait(lock, [&]() { return flag; });
    }
};

void testInvalidatePausedBeforeActionLockDuringCloseNeverTouchesFreedTransfer() {
    UsbSharedHandle<FakeStreamState> handle;
    handle.store(std::make_shared<FakeStreamState>());

    BarrierSignal grabbed_handle;
    BarrierSignal release_invalidate;

    std::thread invalidate_thread([&]() {
        const std::shared_ptr<FakeStreamState> state = handle.load();
        assert(state != nullptr);
        grabbed_handle.signal();
        release_invalidate.wait();

        UsbActionLockOrder::runSerialized(
            state->usb_action_mutex,
            state->mutex,
            [&]() {
                std::vector<FakeTransfer*> to_cancel;
                if (state->stopping || state->closed || 2 <= state->generation) return to_cancel;
                state->generation = 2;
                state->activated = false;
                if (state->output_active && state->output_transfer) {
                    to_cancel.push_back(state->output_transfer.get());
                }
                return to_cancel;
            },
            [&](std::vector<FakeTransfer*> to_cancel) {
                for (FakeTransfer* transfer : to_cancel) {
                    state->cancel_calls.fetch_add(1);
                    if (transfer->freed.load()) {
                        state->cancel_on_freed.fetch_add(1);
                    }
                }
                return 0;
            });
    });

    grabbed_handle.wait();

    // Run full two-phase close() while invalidate_thread still holds shared_ptr<FakeStreamState>.
    const std::shared_ptr<FakeStreamState> closing = handle.detach();
    assert(closing != nullptr);
    assert(handle.load() == nullptr);

    UsbActionLockOrder::runSerialized(
        closing->usb_action_mutex,
        closing->mutex,
        [&]() {
            std::vector<FakeTransfer*> to_cancel;
            closing->stopping = true;
            closing->activated = false;
            if (closing->output_active && closing->output_transfer) {
                to_cancel.push_back(closing->output_transfer.get());
            }
            return to_cancel;
        },
        [&](std::vector<FakeTransfer*> to_cancel) {
            for (FakeTransfer* transfer : to_cancel) {
                closing->cancel_calls.fetch_add(1);
                if (transfer->freed.load()) closing->cancel_on_freed.fetch_add(1);
            }
            return 0;
        });

    // Event thread completes and joins outside locks.
    {
        std::lock_guard<std::mutex> lock(closing->mutex);
        closing->output_active = false;
    }

    UsbActionLockOrder::runSerialized(
        closing->usb_action_mutex,
        closing->mutex,
        [&]() {
            closing->closed = true;
            return 0;
        },
        [&](int) {
            closing->output_transfer->freed.store(true);
            closing->feedback_transfer->freed.store(true);
            return 0;
        });

    release_invalidate.signal();
    invalidate_thread.join();

    assert(closing->closed);
    assert(closing->cancel_calls.load() == 1);  // Only close()'s cancel ran.
    assert(closing->cancel_on_freed.load() == 0);
}

void testInvalidateHoldingActionLockDelaysCloseTeardownUntilCancelCompletes() {
    UsbSharedHandle<FakeStreamState> handle;
    handle.store(std::make_shared<FakeStreamState>());

    BarrierSignal inside_cancel;
    BarrierSignal release_cancel;
    std::atomic<bool> teardown_freed{false};

    std::thread invalidate_thread([&]() {
        const std::shared_ptr<FakeStreamState> state = handle.load();
        assert(state != nullptr);
        UsbActionLockOrder::runSerialized(
            state->usb_action_mutex,
            state->mutex,
            [&]() {
                std::vector<FakeTransfer*> to_cancel;
                if (state->stopping || state->closed || 2 <= state->generation) return to_cancel;
                state->generation = 2;
                state->activated = false;
                if (state->output_active && state->output_transfer) {
                    to_cancel.push_back(state->output_transfer.get());
                }
                return to_cancel;
            },
            [&](std::vector<FakeTransfer*> to_cancel) {
                assert(to_cancel.size() == 1);
                inside_cancel.signal();
                release_cancel.wait();
                state->cancel_calls.fetch_add(1);
                if (to_cancel[0]->freed.load()) {
                    state->cancel_on_freed.fetch_add(1);
                }
                return 0;
            });
    });

    inside_cancel.wait();

    std::shared_ptr<FakeStreamState> closing;
    std::thread close_thread([&]() {
        closing = handle.detach();
        assert(closing != nullptr);
        UsbActionLockOrder::runSerialized(
            closing->usb_action_mutex,
            closing->mutex,
            [&]() {
                closing->stopping = true;
                closing->activated = false;
                return 0;
            },
            [&](int) { return 0; });
        UsbActionLockOrder::runSerialized(
            closing->usb_action_mutex,
            closing->mutex,
            [&]() {
                closing->closed = true;
                return 0;
            },
            [&](int) {
                closing->output_transfer->freed.store(true);
                teardown_freed.store(true);
                return 0;
            });
    });

    // Give close_thread time to detach handle and block on usb_action_mutex.
    while (handle.load() != nullptr) {
        std::this_thread::yield();
    }
    std::this_thread::sleep_for(std::chrono::milliseconds(15));
    assert(!teardown_freed.load());

    release_cancel.signal();
    invalidate_thread.join();
    close_thread.join();

    assert(teardown_freed.load());
    assert(closing->cancel_calls.load() == 1);
    assert(closing->cancel_on_freed.load() == 0);
}

void testSubmitFeedbackRevalidatesAfterInvalidateAndCloseUnderActionLock() {
    auto state = std::make_shared<FakeStreamState>();

    BarrierSignal ready_to_resubmit;
    BarrierSignal release_resubmit;

    // Simulates onTransferComplete deciding resubmit_feedback = true, releasing mutex,
    // and pausing right before submitFeedback acquires usb_action_mutex -> mutex.
    std::thread feedback_thread([&]() {
        bool resubmit = false;
        {
            std::lock_guard<std::mutex> lock(state->mutex);
            resubmit = !state->stopping && !state->failed && state->activated;
        }
        assert(resubmit);
        ready_to_resubmit.signal();
        release_resubmit.wait();

        const bool submitted = UsbActionLockOrder::runSerialized(
            state->usb_action_mutex,
            state->mutex,
            [&]() {
                if (state->stopping || state->closed || state->failed || !state->activated ||
                    state->feedback_active || !state->feedback_transfer) {
                    return false;
                }
                state->feedback_active = true;
                ++state->active_feedback;
                return true;
            },
            [&](bool ready) {
                if (!ready) return false;
                state->submit_feedback_calls.fetch_add(1);
                if (state->feedback_transfer->freed.load() || !state->activated) {
                    state->submit_on_freed_or_inactive.fetch_add(1);
                }
                return true;
            });
        assert(!submitted);
    });

    ready_to_resubmit.wait();

    // Interleave invalidate(2) before feedback_thread enters usb_action_mutex.
    UsbActionLockOrder::runSerialized(
        state->usb_action_mutex,
        state->mutex,
        [&]() {
            state->generation = 2;
            state->activated = false;
            return 0;
        },
        [&](int) { return 0; });

    release_resubmit.signal();
    feedback_thread.join();

    assert(state->submit_feedback_calls.load() == 0);
    assert(state->submit_on_freed_or_inactive.load() == 0);
    assert(state->active_feedback == 0);
    assert(!state->feedback_active);
}

}  // namespace

int main() {
    testInvalidatePausedBeforeActionLockDuringCloseNeverTouchesFreedTransfer();
    testInvalidateHoldingActionLockDelaysCloseTeardownUntilCancelCompletes();
    testSubmitFeedbackRevalidatesAfterInvalidateAndCloseUnderActionLock();
    std::cout << "usb_stream_lifetime_interleaving_test passed" << std::endl;
    return 0;
}
