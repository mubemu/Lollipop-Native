#pragma once
#include "display_time.h"
#include "paired.h"

namespace thor_lsfg_pace {
// On a confirmed late-original pattern, move the original queue call up to 4 ms earlier, after the restore
// command has been submitted. Desired display times stay exactly 2T apart.
// The next midpoint retains the unadvanced original's nominal phase.
class OriginalPhase {
    using Time = Clock::time_point;
    using Ns = std::chrono::nanoseconds;
    PairSpacing base_;
    Time promised_{}, issued_{};
public:
    void Reset() { promised_ = issued_ = {}; base_.Reset(); }

    template<class Now, class Hold>
    void Before(uint64_t ns, Now now, Hold hold) {
        if (!active.fn) { Reset(); return; }
        // A very fast return can reach this point before the old deadline.
        // Treat that short interval as pending, never as clock reversal.
        base_.Before(ns, [&] {
            const auto t = now();
            if (t >= issued_ && t < promised_) return promised_;
            return t;
        },hold);
        promised_ = issued_ = {};
    }
    void Before(uint64_t ns) { Before(ns, [] { return Clock::now(); }, wait); }

    Time Deadline(Time first, uint64_t ns, uint32_t generated, const PairTargets& targets,
                  const VkPresentInfoKHR& info) {
        promised_ = issued_ = {};
        const auto original = first + Ns(ns);
        const auto* probe = thor_pair_probe::thor_pair_probe_current();
        if (!probe || !active.fn || !active.timed || active.lead != 3 || generated != 1 ||
            ns < 16200000 || ns > 17300000 || info.pNext || info.swapchainCount != 1 ||
            !info.pSwapchains || !info.pImageIndices || probe->invalid || probe->count != 1 ||
            probe->policy != thor_pair_probe::Policy::Baseline || !probe->advance) return original;
        const auto& m = probe->members[0];
        if (!m.id || m.id == UINT32_MAX || !m.issue || (!probe->reuse && m.returned < m.issue) ||
            !m.desired || m.desired != targets.Desired(false) ||
            targets.Desired(true) - m.desired != ns) return original;
        promised_ = original;
        return original - std::chrono::milliseconds(4);
    }

    template<class Present, class Now>
    VkResult Original(uint64_t ns, Present present, Now now) {
        auto* probe = thor_pair_probe::thor_pair_probe_current();
        const bool reuse = probe && probe->reuse && active.fn && active.timed && active.lead == 3 &&
                           ns >= 16200000 && ns <= 17300000;
        if (promised_ == Time{} && !reuse) return base_.Original(ns,present);
        const auto issued = now();
        if (reuse) probe->stamp = uint64_t(std::chrono::duration_cast<Ns>(
            issued.time_since_epoch()).count());
        const auto result = present();
        if (result != VK_SUCCESS && result != VK_SUBOPTIMAL_KHR) {
            Reset();
        } else {
            issued_ = issued;
            // The unmodified scheduler still owns its 500 us phase correction.
            base_.After(ns, issued > promised_ ? issued : promised_, result, true);
        }
        return result;
    }
    template<class Present>
    VkResult Original(uint64_t ns, Present present) {
        return Original(ns,present,[] { return Clock::now(); });
    }
};
} // namespace thor_lsfg_pace
