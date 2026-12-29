#pragma once
#include "pace.h"
#include "thor_pair_probe.h"
#include <cstdint>
#include <limits>

namespace thor_lsfg_pace {
// Per swapchain. The caller only opts in on an enabled Google timing extension
// with a measured panel period. This never sleeps or changes source timing.
class PairTargets {
    uint64_t previous_ = 0;
    uint64_t desired_ = 0;
    uint64_t step_ = 0;
    uint64_t offset_ = 0;
    uint32_t lead_ = 0;
    mutable uint32_t nextId_ = 0x10000000u;
public:
    void Reset() { previous_=desired_=step_=offset_=0;lead_=0; }
    void Start(bool enabled,uint64_t ns,uint64_t now) {
        if(!enabled || ns<16200000 || ns>17300000 || !now ||
           now>std::numeric_limits<uint64_t>::max()-8*ns) { Reset();return; }
        // Leave the optical-flow dispatch time to retire. Both members of
        // the pair use this same clock. Re-anchor after a delayed pair.
        auto* probe=thor_pair_probe::thor_pair_probe_current();
        if (probe && probe->reuse) probe->stamp = now;
        // Short aims for half an output interval, one refresh on this panel.
        // Neither the CPU spacing nor the midpoint/original order is changed.
        const bool reduced=probe && probe->policy==thor_pair_probe::Policy::Short;
        const uint32_t lead=reduced?1u:active.lead;
        if (lead<1 || lead>3) { Reset();return; }
        const uint64_t target=now+(ns*lead)/2;
        const uint64_t predicted=desired_+2*step_;
        if(previous_ && step_==ns && lead_==lead && previous_<now && now-previous_<3*ns &&
           predicted>=target-ns/2 && predicted<=target+ns/4) {
            desired_=predicted;
        } else desired_=target;
        // Offset only outgoing marks. Keep the unshifted phase in the predictor.
        offset_ = lead==3 && active.fn && active.timed && probe && !probe->advance &&
            probe->policy==thor_pair_probe::Policy::Baseline && probe->offset>=ns/4 &&
            probe->offset<=ns/2 ? probe->offset : 0;
        previous_=now;
        step_=ns;
        lead_=lead;
    }
    uint64_t Desired(bool original) const {return desired_+offset_+(original?step_:0);}
    template<class Call>
    VkResult Send(const VkPresentInfoKHR& info,bool original,Call call) const {
        if(!desired_ || !active.fn || !active.timed || info.pNext ||
           info.swapchainCount!=1 || !info.pSwapchains || !info.pImageIndices ||
           nextId_==std::numeric_limits<uint32_t>::max())return call(&info);
        auto* probe=thor_pair_probe::thor_pair_probe_current();
        const bool id_only=probe && probe->policy==thor_pair_probe::Policy::IdOnly;
        VkPresentTimeGOOGLE mark{++nextId_,id_only ? uint64_t(0) : Desired(original)};
        VkPresentTimesInfoGOOGLE timing{VK_STRUCTURE_TYPE_PRESENT_TIMES_INFO_GOOGLE,nullptr,1,&mark};
        auto copy=info;
        copy.pNext=&timing;
        if(probe) return probe->Save(original,mark,[&]{return call(&copy);});
        return call(&copy);
    }
};
} // namespace thor_lsfg_pace
