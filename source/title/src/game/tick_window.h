#pragma once

#include <cstdint>

namespace lollipop {
// Measure a continuous series of completed tick intervals on one thread.
// Delta belongs to the tick ending each interval. Never invent a first delta
// or bridge a pause, another ticking thread or a skipped sequence.
struct TickSpan {
  uint32_t first{}, last{}, flags{};
  uint64_t wall_us{}, simulation_us{}, min_us{}, max_us{};
};
class TickWindow {
 public:
  bool Observe(uint32_t sequence, uint64_t now_us, double delta, TickSpan& out) {
    if (!started_) { Reset(sequence, now_us); return false; }
    const bool forward = now_us > previous_;
    if (!forward || now_us - previous_ > 500000) span_.flags |= 1;
    if (sequence != span_.last + 1 || sequence <= span_.last) span_.flags |= 2;
    if (!(delta > 0.0 && delta <= 0.5)) span_.flags |= 4;
    if (!span_.flags) {
      const auto us = static_cast<uint64_t>(delta * 1000000.0 + 0.5);
      if (span_.first == span_.last || us < span_.min_us) span_.min_us = us;
      if (us > span_.max_us) span_.max_us = us;
      span_.simulation_us += us;
    }
    span_.last = sequence;
    span_.wall_us = now_us > start_ ? now_us - start_ : 0;
    previous_ = now_us;
    if (!span_.flags && span_.wall_us < 1000000 && sequence - span_.first < 240) return false;
    out = span_;
    Reset(sequence, now_us);
    return true;
  }
 private:
  void Reset(uint32_t sequence, uint64_t now_us) {
    span_ = {};
    span_.first = span_.last = sequence;
    start_ = previous_ = now_us;
    started_ = true;
  }
  bool started_{};
  uint64_t start_{}, previous_{};
  TickSpan span_{};
};
}  // namespace lollipop
