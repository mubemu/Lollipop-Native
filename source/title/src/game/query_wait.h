#pragma once
#include <cstdint>

namespace lollipop {
// Delay only the retry path of the blocking query. The original loop
// still performs every poll and owns its exit test. Never infer readiness.
struct QueryWait {
  uint32_t object{};
  unsigned remaining{};
  void Begin(uint32_t id) {
    object = id;
    remaining = 8;
  }
  bool Pause(uint32_t id) {
    if (!id || id != object) return false;
    if (remaining) {
      --remaining;
      return false;
    }
    remaining = 3;
    return true;
  }
};
}
