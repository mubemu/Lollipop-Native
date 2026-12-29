#pragma once
#include "lsfg_paced.h"
#include <chrono>
#include <thread>

namespace thor_lsfg_pace {
using Clock = std::chrono::steady_clock;
struct Gate {
    thor_lsfg_queue_gate fn;
    void* user;
    bool timed = false;
    uint32_t lead = 3;  // In units of one panel refresh, not one output interval.
};
inline thread_local Gate active{};

// Only the upstream delay after submission of the restore command is released.
// Neither the driver requests nor queue operations run outside the queue lock.
inline void wait(Clock::time_point target) {
    if (target <= Clock::now()) return;
    const auto gate = active;
    if (!gate.fn) {
        std::this_thread::sleep_until(target);
        return;
    }
    gate.fn(gate.user, false);
    struct Reacquire {
        Gate callback;
        ~Reacquire() { callback.fn(callback.user, true); }
    } lock{gate};
    std::this_thread::sleep_until(target);
}
}  // namespace thor_lsfg_pace
