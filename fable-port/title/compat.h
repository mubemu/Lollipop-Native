// Only the generated units need the two header-only arithmetic helpers from the emitter.
// All guest context, dispatch, imports, MMIO, memory and thread types come from the runtime SDK.
#pragma once
#include "emitter/fpu.h"
#include "emitter/vmx.h"

static_assert(sizeof(PPCRegister)==8 && sizeof(PPCVRegister)==16 && sizeof(PPCCRRegister)==4);
static_assert(alignof(PPCContext)==64 && sizeof(PPCContext)%64==0);
static_assert(REX_PLATFORM_ANDROID && sizeof(void*)==8);
static_assert(REX_PHYS_HOST_OFFSET(0xe0000000u)==0);
namespace rex::ppc {
inline constexpr u32 kRedZone=1344;
}
namespace title_abi {
// This manifest has no mtvscr writer. The emitter initializes NJ to zero.
// Reject a future writer or a changed instruction profile before compiling.
constexpr bool vector_nj(const PPCContext&) noexcept {return false;}
inline void set_flush(PPCFPSCRRegister& reg,bool on) noexcept {
    if(on)reg.enableFlushMode();
    else reg.disableFlushMode();
}
inline void clear_flush(PPCFPSCRRegister& reg) noexcept {
    reg.csr&=~static_cast<u32>(PPCFPSCRRegister::FlushMask);
    reg.setcsr(reg.csr);
}
// Invert the runtime's *ARM* rounding table. The v0.10 HostToGuest
// member uses the x86 ordering of upward and downward rounding.
inline u32 from_host(PPCFPSCRRegister& reg) noexcept {
    static_assert(PPCFPSCRRegister::RoundShift==22);
    constexpr u32 inverse[4]={0,2,3,1};
    static_assert([]{
        for(unsigned i=0;i<4;++i){
            constexpr u32 map[4]={0,2,3,1};
            if(map[rex::platform::FPSCRPlatform::GuestToHost[i]>>22]!=i)return false;
        }
        return true;
    }());
    reg.csr=reg.getcsr();
    return inverse[(reg.csr>>22)&3];
}
} // namespace title_abi

// Map the emitter's known stack addresses to the SDK's ordinary Android accessors.
#define REX_STACK_LOAD_U8 REX_LOAD_U8
#define REX_STACK_LOAD_U16 REX_LOAD_U16
#define REX_STACK_LOAD_U32 REX_LOAD_U32
#define REX_STACK_LOAD_U64 REX_LOAD_U64
#define REX_STACK_STORE_U8 REX_STORE_U8
#define REX_STACK_STORE_U16 REX_STORE_U16
#define REX_STACK_STORE_U32 REX_STORE_U32
#define REX_STACK_STORE_U64 REX_STORE_U64
#define REX_GPU_LOAD32 REX_MM_LOAD_U32
#define REX_GPU_STORE32 REX_MM_STORE_U32
#define REX_APU_LOAD32 REX_MM_LOAD_U32
#define REX_APU_STORE32 REX_MM_STORE_U32
#define REX_MUSTTAIL [[clang::musttail]]
