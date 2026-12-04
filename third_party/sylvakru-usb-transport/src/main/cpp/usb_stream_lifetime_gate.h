#pragma once

#include <memory>
#include <mutex>
#include <utility>

template <typename T>
class UsbSharedHandle {
public:
    void store(std::shared_ptr<T> value) {
        std::lock_guard<std::mutex> lock(mutex_);
        value_ = std::move(value);
    }

    std::shared_ptr<T> load() const {
        std::lock_guard<std::mutex> lock(mutex_);
        return value_;
    }

    std::shared_ptr<T> detach() {
        std::lock_guard<std::mutex> lock(mutex_);
        std::shared_ptr<T> previous;
        previous.swap(value_);
        return previous;
    }

private:
    mutable std::mutex mutex_;
    std::shared_ptr<T> value_;
};

/**
 * Enforces the strict lock order `usb_action_mutex -> state_mutex` for every
 * libusb transfer submission, cancellation, and teardown phase so that:
 * 1. `submitFeedback` never releases `state_mutex` before acquiring
 *    `usb_action_mutex` and calling `libusb_submit_transfer`;
 * 2. `invalidate` never cancels a transfer after `close` enters final teardown;
 * 3. `close` drains any in-flight `usb_action_mutex` holder before freeing
 *    libusb transfers/handle/context, while joining the event thread outside locks.
 */
class UsbActionLockOrder {
public:
    template <typename StateLockedFn, typename ActionFn>
    static auto runSerialized(
        std::mutex& usb_action_mutex,
        std::mutex& state_mutex,
        StateLockedFn&& under_state_lock,
        ActionFn&& under_action_lock_only) {
        std::lock_guard<std::mutex> action_lock(usb_action_mutex);
        auto decision = [&]() {
            std::lock_guard<std::mutex> state_lock(state_mutex);
            return under_state_lock();
        }();
        return under_action_lock_only(std::move(decision));
    }
};
