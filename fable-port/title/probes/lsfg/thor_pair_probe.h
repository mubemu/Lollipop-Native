#pragma once
// QA only. Lifetime is one swapchain on its existing presentation thread.
// No queue operations, polling loop, hardware waits, or cross-thread queries.
#include "lsfg_paced.h"
#include <array>
#include <chrono>
#include <cstdint>
#include <utility>

namespace thor_pair_probe {
using U = uint32_t;
using Q = uint64_t;
inline Q Now() {
  return Q(std::chrono::duration_cast<std::chrono::nanoseconds>(
      std::chrono::steady_clock::now().time_since_epoch()).count());
}
enum class Policy : U { Off, IdOnly, Baseline, Short };
struct Member {
  Q desired{}, issue{}, returned{};
  U id{};
};
struct Capture {
  Policy policy{};
  Member members[2]{};
  U count{};
  bool invalid{}, advance{}, reuse{};
  // Release feedback reuses the bridge's pre-submit clock reads. A zero
  // return stamp explicitly indicates an unmeasured queue call.
  Q stamp{}, offset{};
  template<class Call>
  VkResult Save(bool original, const VkPresentTimeGOOGLE& info, Call submit) {
    const auto before = reuse ? stamp : Now();
    const VkResult result = submit();
    const auto after = reuse ? Q{} : Now();
    if (count > 1 || original != (count == 1) || !before || (!reuse && after < before) ||
        (result != VK_SUCCESS && result != VK_SUBOPTIMAL_KHR)) {
      invalid = true;
    } else {
      members[count++] = {info.desiredPresentTime, before, after, info.presentID};
    }
    return result;
  }
};
// Defined once beside the linked adapter. A stale archive must fail to link,
// instead of enabling conventional timing in an ID-only measurement.
extern "C" Capture* thor_pair_probe_swap(Capture* value) noexcept;
inline thread_local Capture* current{};
inline Capture* thor_pair_probe_current() noexcept { return current; }
class Scope {
  Capture* old_{};
  bool active_{};
 public:
  explicit Scope(Capture* value) : active_(value != nullptr) {
    if (active_) old_ = thor_pair_probe_swap(value);
  }
  ~Scope() { if (active_) thor_pair_probe_swap(old_); }
  Scope(const Scope&) = delete;
  Scope& operator=(const Scope&) = delete;
};

struct Entry {
  Member mark{};
  Q serial{};
  bool original{};
};
class Journal {
  std::array<Entry, 128> slots_{};
  PFN_vkGetPastPresentationTimingGOOGLE get_{};
  VkDevice device_{};
  VkSwapchainKHR chain_{};
  Q last_{};
  U skip_{};
  bool armed_{};
 public:
  Policy policy{};
  Q epoch{};
  U sent{}, reported{}, overwritten{}, invalid{}, foreign{}, partial{}, errors{}, polls{};
  static Policy Choose(const char* selection, bool timed, bool supported) {
    if (!supported || !selection || !selection[0] || selection[1]) return Policy::Off;
    if (*selection == '1') return timed ? Policy::Baseline : Policy::IdOnly;
    if (*selection == '2' && timed) return Policy::Short;
    return Policy::Off;
  }
  void Configure(const char* selection, bool timed, VkDevice device, VkSwapchainKHR chain,
                 PFN_vkGetPastPresentationTimingGOOGLE fn, Q period, Q now) {
    *this = Journal{};
    policy = Choose(selection, timed, device && chain && fn && now &&
                    period >= 8100000 && period <= 8650000);
    if (policy == Policy::Off) return;
    epoch = now;
    get_ = fn;
    device_ = device;
    chain_ = chain;
  }
  bool Enabled() const { return policy != Policy::Off; }
  void Register(Q serial, const Capture& pair, bool accepted) {
    if (!accepted || !Enabled()) return;
    const auto& a = pair.members[0];
    const auto& b = pair.members[1];
    if (!serial || serial <= last_ || pair.invalid || pair.policy != policy ||
        pair.count != 2 || !a.id || !b.id || a.id + 1 != b.id ||
        !a.issue || (pair.reuse ? (a.returned || b.returned || b.issue <= a.issue)
                               : (a.issue > a.returned || b.issue < a.returned || b.issue > b.returned)) ||
        (policy == Policy::IdOnly ? (a.desired || b.desired)
                                 : (!a.desired || b.desired <= a.desired))) {
      ++invalid;
      return;
    }
    last_ = serial;
    for (U j=0; j<2; ++j) {
      const auto& m = pair.members[j];
      auto& slot = slots_[m.id % slots_.size()];
      if (slot.serial) ++overwritten;
      slot = {m,serial,j!=0};
      ++sent;
    }
    armed_ = true;
  }
  // Invoked after releasing the present queue and recording ThorFresh.
  // At most one fixed-capacity query on every second newly accepted pair.
  // Previously returned IDs are retired even when the timing is invalid.
  template<class Emit>
  void Drain(Emit emit) {
    if (!Enabled() || !armed_ || !get_) return;
    armed_ = false;
    if (++skip_ < 2) return;
    skip_ = 0;
    std::array<VkPastPresentationTimingGOOGLE,16> past{};
    U n = U(past.size());
    const VkResult result = get_(device_,chain_,&n,past.data());
    const Q now = Now();
    ++polls;
    if ((result != VK_SUCCESS && result != VK_INCOMPLETE) || n > past.size()) {
      ++errors;
      // Preserve the chosen presentation policy even if feedback is unavailable.
      // Never issue another query in this swapchain after a hard error.
      get_ = nullptr;
      return;
    }
    if (result == VK_INCOMPLETE) ++partial;
    for (U i=0; i<n; ++i) {
      const auto& r = past[i];
      Entry& slot = slots_[r.presentID % slots_.size()];
      if (!slot.serial || slot.mark.id != r.presentID) { ++foreign; continue; }
      const auto saved = slot;
      slot = {};
      if (r.desiredPresentTime != saved.mark.desired || !r.actualPresentTime ||
          r.actualPresentTime < saved.mark.issue || r.actualPresentTime > now ||
          r.earliestPresentTime > r.actualPresentTime ||
          now - saved.mark.issue > 2000000000ull) {
        ++invalid;
        continue;
      }
      ++reported;
      emit(saved,r);
    }
  }
};
} // namespace thor_pair_probe
