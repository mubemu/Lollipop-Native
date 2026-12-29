// Timing and profile behavior adapted from the user's source/title and
// kxrxh/lollipop-chainsaw-recomp. See LICENSE.lollipop for the BSD terms.
#include "game/guest_memory.h"
#include "game/timing_hooks.h"
#include "game/combat_timing.h"
#include <atomic>
#include <cmath>
#include <cstdlib>
#include <cstdint>
#include <rex/runtime.h>
#include <cerrno>
#include <jni.h>
#include <time.h>
#include "local_timing.inc"
namespace {
std::atomic<std::uint64_t> ticks{0};
thread_local double delta_seconds = 0;
std::uint8_t* GuestBase() {
    auto* runtime = rex::Runtime::instance();
    return runtime ? runtime->virtual_membase() : nullptr;
}
} // namespace
#include "streaming.h"

namespace {
thread_local std::uint32_t query_object=0,query_attempts=0;
}
namespace lollipop {
double engine_tick_delta() { return delta_seconds; }
}

void lollipop_present_interval(PPCRegister& interval) { interval.u64 = 1; }
void lollipop_tick_limit(PPCRegister& limit) { limit.f64 = 60.0; }
void lollipop_tick_trace(PPCRegister&, PPCRegister& delta) {
    delta_seconds=delta.f64;
    ticks.fetch_add(1,std::memory_order_relaxed);
}

// Leave the first eight query retries untouched. Back off on every fourth
// subsequent retry, preserving the caller's error state and the guest timeout.
void lollipop_query_begin_wait(PPCRegister& object) {
    query_object=object.u32;
    query_attempts=0;
}
void lollipop_query_retry(PPCRegister& object) {
    if(!query_object || query_object!=object.u32 || query_attempts>=8+4*16384)return;
    const auto n=++query_attempts;
    if(n<=8||((n-9)&3))return;
    const int saved=errno;
    constexpr timespec delay{0,25000};
    nanosleep(&delay,nullptr);
    errno=saved;
}
namespace {
bool EffectDisabled(const char* key) {
    const char* value = std::getenv(key);
    return !value || value[0] != '1' || value[1] != 0;
}
}
void lollipop_film_grain(PPCRegister& strength) {
    static const bool disabled = EffectDisabled("THOR_GRAIN");
    if (disabled) strength.f64 = 0;
}
void lollipop_depth_of_field(PPCRegister& proxy) {
    static const bool disabled = EffectDisabled("THOR_DOF");
    if (!disabled || !lollipop::guest_memory::valid(proxy.u32, 32)) return;
    if (auto* base = GuestBase()) {
        rex::memory::store_and_swap<uint32_t>(base + proxy.u32 + 20, 0);
        rex::memory::store_and_swap<uint32_t>(base + proxy.u32 + 28, 0);
    }
}

extern "C" uint64_t rex_thor_native_frames();
extern "C" uint64_t rex_thor_generated_frames();
extern "C" uint32_t rex_thor_lsfg_advanced(uint32_t,uint32_t,uint32_t,uint32_t,uint32_t,uint32_t,uint32_t);
extern "C" uint32_t rex_thor_lsfg_status();
extern "C" uint32_t rex_thor_lsfg_repair(int);
extern "C" JNIEXPORT jint JNICALL
Java_io_candy_fableport_GameActivity_frameRepair(JNIEnv*, jclass, jint enabled) {
    return static_cast<jint>(rex_thor_lsfg_repair(enabled));
}
extern "C" JNIEXPORT jboolean JNICALL
Java_io_candy_fableport_GameActivity_setFrameOptions(JNIEnv*, jclass, jint mode, jint source,
                                                    jint pacing,jint history,jint lead,jint flow,jint quality) {
    if (unsigned(mode)>1 || (source!=30 && source!=60) || unsigned(pacing)>1 ||
        unsigned(history)>1 || lead<1 || lead>3 || (flow!=50 && flow!=75 && flow!=100) ||
        unsigned(quality)>1) return JNI_FALSE;
    return rex_thor_lsfg_advanced(mode,source,pacing,history,lead,flow,quality)==1 ? JNI_TRUE : JNI_FALSE;
}
extern "C" JNIEXPORT jint JNICALL
Java_io_candy_fableport_GameActivity_frameStatus(JNIEnv*, jclass) {
    return static_cast<jint>(rex_thor_lsfg_status());
}
extern "C" void rex_thor_radar_enable(bool);
extern "C" uint64_t rex_thor_radar_read(uint32_t*,uint32_t);
extern "C" JNIEXPORT void JNICALL
Java_io_candy_fableport_GameActivity_enableRadar(JNIEnv*,jclass,jboolean active) {
    rex_thor_radar_enable(active == JNI_TRUE);
}
extern "C" JNIEXPORT jlong JNICALL
Java_io_candy_fableport_GameActivity_readRadar(JNIEnv* env,jclass,jintArray out) {
    constexpr jsize kPixels = 128 * 128 + 320 * 80 + 208 * 124;
    if (!out || env->GetArrayLength(out) != kPixels) return 0;
    // Copy from the completed mailbox before touching Java memory. Never
    // retain a pointer to a managed array while a frame is in flight.
    static thread_local uint32_t pixels[kPixels];
    static_assert(sizeof(jint)==sizeof(uint32_t));
    const auto serial=rex_thor_radar_read(pixels,kPixels);
    if (serial) env->SetIntArrayRegion(out,0,kPixels,reinterpret_cast<const jint*>(pixels));
    return static_cast<jlong>(serial);
}
extern "C" JNIEXPORT jlong JNICALL
Java_io_candy_fableport_GameActivity_nativeFrames(JNIEnv*, jclass) {
    return static_cast<jlong>(rex_thor_native_frames());
}
extern "C" JNIEXPORT jlong JNICALL
Java_io_candy_fableport_GameActivity_generatedFrames(JNIEnv*,jclass) {
    return static_cast<jlong>(rex_thor_generated_frames());
}

void lollipop_trail_minimum_step(PPCRegister& minimum) { minimum.f64 *= 0.5; }
void lollipop_trail_inertia(PPCRegister& control, PPCRegister& step, PPCRegister& x,
                            PPCRegister& y, PPCRegister& z) {
    const double frames = 30.0 * step.f64;
    if (!(frames > 0 && frames < 1) ||
        !lollipop::guest_memory::valid(control.u32, 0x154)) return;
    auto* base = GuestBase();
    if (!base) return;
    const double m = rex::memory::load_and_swap<float>(base + control.u32 + 0x150);
    if (!(m > 0 && m <= 1)) return;
    const double retained = std::pow(m, frames);
    step.f64 *= retained / m;
    const double impulse = m == 1 ? frames : (1 - retained) / (1 - m);
    x.f64 *= impulse;
    y.f64 *= impulse;
    z.f64 *= impulse;
}

void lollipop_finisher_multiply(PPCRegister& frame, PPCRegister& left, PPCRegister& right) {
    if (auto* base = GuestBase())
        lollipop::correct_finisher_multiply(base, frame.u32, delta_seconds, left, right);
}

void lollipop_attack_homing(PPCRegister& frame, PPCRegister& current) {
    if (auto* base = GuestBase())
        lollipop::correct_attack_homing(base, frame.u32, current.u32);
}

bool lollipop_transition_object_missing(PPCRegister& object) { return object.u32 == 0; }

bool lollipop_skip_startup_live_check(PPCRegister& frame, PPCRegister& result) {
    using namespace lollipop::guest_memory;
    if (!valid(frame.u32, 20)) return false;
    const auto* base = GuestBase();
    if (!base) return false;
    const auto node = read(base, frame.u32 + 16);
    // The offline-only title path handles the original startup leaderboard
    // prompt. All other script nodes and owners keep their original flow.
    if (!named(base, node, "XBLCheck_Start") ||
        !named(base, read(base, node + 40), "ASH_SystemInit")) return false;
    result.u64 = 1;
    return true;
}
