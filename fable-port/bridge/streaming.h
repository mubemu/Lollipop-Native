#pragma once
// Retain a recently upgraded, small mip under a strict device memory budget.
// Only the volatile resource identity and upgrade tick are needed by the scheduler.
#include <atomic>
#include <cstdint>
#include <rex/ppc/context.h>
#include <rex/ppc/func.h>

namespace streaming {
using U=std::uint32_t;
using Q=std::uint64_t;
constexpr auto mo=std::memory_order_relaxed;
static_assert(std::atomic<Q>::is_always_lock_free);
inline std::atomic<Q> last[4096]{};
constexpr U slot(U id) noexcept {return U((id>>2)*0x9e3779b1u)>>20;}
constexpr U floor_bytes=16u<<20;
constexpr U max_delta=256u<<10;
constexpr U inventory=8u<<20;
constexpr U tick_mask=0x3fffffffu;
struct Kept { U key{},when{},bytes{}; };
inline Kept held[256];
inline std::atomic_flag guard=ATOMIC_FLAG_INIT;
inline U total=0,entries=0;
struct Lock {
    bool ok=!guard.test_and_set(std::memory_order_acquire);
    ~Lock(){if(ok)guard.clear(std::memory_order_release);}
};
// A dense table avoids losing unrelated grants that hash to one slot.
// Inspect only live entries. A moved entry still needs an expiry check.
constexpr U capacity=sizeof(held)/sizeof(held[0]);
inline U prune(U tick,U window,U resource) noexcept {
    U found=capacity;
    for(U i=0;i<entries;){
        auto& k=held[i];
        const U age=(tick-k.when)&tick_mask;
        if(age<window || age>tick_mask/2){
            if(k.key==resource)found=i;
            ++i;
            continue;
        }
        total-=k.bytes;
        --entries;
        if(i!=entries)k=held[entries];
        held[entries]={};
    }
    return found;
}
inline bool reserve(U resource,U when,U delta,U tick,U window) noexcept {
    if(!resource || !delta || delta>max_delta || !window || window>120 ||
       ((tick-when)&tick_mask)>=window)return false;
    Lock lock;
    if(!lock.ok)return false;
    const U index=prune(tick,window,resource);
    if(index<entries){
        const auto& k=held[index];
        if(k.when==when && k.bytes==delta)return true;
        // An older grant for this exact resource is still live. Never
        // refresh its age or replace its memory charge on a new request.
        
        return false;
    }
    if(entries==capacity || total>inventory-delta)return false;
    held[entries]={resource,when,delta};
    total+=delta;
    ++entries;
    return true;
}
enum class Result { Pass, Pressure, Old, Eligible };
constexpr Result classify(U resource,Q prev,U tick,U window,int free_bytes,int balance,
                          U current_size,U wanted_size) noexcept {
    if(!window || window>120 || !resource || current_size<=wanted_size ||
       current_size-wanted_size>max_delta)return Result::Pass;
    if(free_bytes<int(floor_bytes) || balance<int(floor_bytes))return Result::Pressure;
    if(U(prev>>32)!=resource || ((prev>>30)&3))return Result::Pass;
    return ((tick-U(prev))&0x3fffffffu)<window?Result::Eligible:Result::Old;
}

} // namespace streaming

REX_EXTERN(__imp__sub_82984F50);
extern "C" REX_FUNC(sub_82984F50) {
    using namespace streaming;
    const U resource=ctx.r31.u32,src=ctx.r4.u32,dst=ctx.r6.u32,count=ctx.r29.u32;
    if(U(ctx.lr)==0x823d3b28u && resource && count && count<=32 && !ctx.r30.u32 &&
       src<32 && dst<32 && (!src || !dst) && dst-src==ctx.r26.u32){
        const U group=dst>src?0:dst<src?1:2;
        const Q mark=(Q(resource)<<32)|(Q(group)<<30)|(U(ticks.load(mo))&tick_mask);
        last[slot(resource)].store(mark,mo);
    }
    [[clang::musttail]] return __imp__sub_82984F50(ctx,base);
}

extern "C" bool thor_stream_hold(unsigned resource,int free_bytes,int balance,
                                 unsigned current_size,unsigned wanted_size) noexcept {
    using namespace streaming;
    constexpr U window=120;
    const U tick=U(ticks.load(mo));
    const Q token=last[slot(resource)].load(mo);
    if(classify(resource,token,tick,window,free_bytes,balance,current_size,wanted_size)
            !=Result::Eligible)return false;
    const U charge=(current_size-wanted_size+4095u)&~4095u;
    return reserve(resource,U(token)&tick_mask,charge,tick,window);
}
