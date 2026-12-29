#pragma once
#include "pace.h"
#include <cstdlib>

namespace thor_lsfg_pace {
// One pending interval belongs exclusively to one swapchain runtime. An empty
// history has no pacing debt. No guest time or display deadlines are altered.
class PairSpacing {
    using Time = Clock::time_point;
    Time last_{};
    uint64_t interval_ = 0;
    bool continuing_ = false;
    static bool Panel() {
        static const bool panel=[](){
            const char* s=std::getenv("THOR_LSFG_PANEL");
            return s && s[0]=='1' && !s[1];
        }();
        return panel;
    }
public:
    static bool Supports(uint64_t ns) {
        if (ns >= 16200000u && ns <= 17300000u) return true;
        // Both presentation edges need the same minimum separation. The
        // shorter ranges are the 120 Hz midpoint and the two reduced delays.
        if (!((ns >= 8100000u && ns <= 8650000u) ||
              (ns >= 7100000u && ns <= 7650000u) ||
              (ns >= 15200000u && ns < 16200000u))) return false;
        return Panel();
    }
    void Reset() { interval_ = 0; continuing_ = false; }
    template<class Now,class Wait>
    void Before(uint64_t ns, Now now, Wait hold) {
        const bool armed = interval_ && interval_ == ns;
        Reset(); // Consume at most once, including a failed submit or a late wake.
        if (!armed) return;
        const auto current = now();
        if (current < last_) return;
        continuing_ = true;
        const auto gap = std::chrono::nanoseconds(ns);
        if (current - last_ < gap) hold(last_ + gap);
    }
    void Before(uint64_t ns) {
        if (!active.fn) { Reset(); return; }
        Before(ns, [] { return Clock::now(); }, wait);
    }
    // Timestamp immediately before the original queue call. Driver blocking
    // time counts toward the separation, preventing an extra sleep on return.
    template<class Present>
    VkResult Original(uint64_t ns, Present submit) {
        if (!active.fn || !Supports(ns)) { Reset(); return submit(); }
        const auto issued = Clock::now();
        const auto result = submit();
        After(ns, issued, result, active.timed && Panel());
        return result;
    }
    void After(uint64_t ns, Time issued, VkResult result, bool timed=false) {
        if (Supports(ns) && (result == VK_SUCCESS || result == VK_SUBOPTIMAL_KHR)) {
            // Keep the measured nominal period when an otherwise on-time
            // pair only overslept by scheduler noise. Never carry an earlier
            // anchor across a missing present, rate change or genuine stall.
            const auto period = std::chrono::nanoseconds(ns * 2);
            if (timed && continuing_ && ns>=16200000u && issued>=last_ &&
                issued-last_>=period && issued-last_-period<=std::chrono::microseconds(500)) {
                last_ += period;
            } else {
                last_ = issued;
            }
            continuing_ = false;
            interval_ = ns;
        } else Reset();
    }
};
} // namespace thor_lsfg_pace
