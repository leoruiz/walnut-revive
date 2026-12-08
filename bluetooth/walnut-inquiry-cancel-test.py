#!/usr/bin/env python3
"""Compile and replay the exact added guard against a pinned HCI source file."""
import os
from pathlib import Path
import subprocess
import sys
import tempfile


def main():
    source = Path(sys.argv[1]).read_bytes()
    patch = Path(__file__).resolve().with_name("walnut-inquiry-cancel.patch")
    with tempfile.TemporaryDirectory() as work:
        layer = Path(work) / "system/gd/hci/hci_layer.cc"
        layer.parent.mkdir(parents=True)
        layer.write_bytes(source)
        subprocess.run(["git", "apply", "--check", str(patch)], cwd=work, check=True)
        subprocess.run(["git", "apply", str(patch)], cwd=work, check=True)
        before = "  void on_hci_event(EventView event) {\n    ASSERT(event.IsValid());\n"
        after = "    if (command_queue_.empty()) {"
        guard = layer.read_text().split(before, 1)[1].split(after, 1)[0]
        assert "Ignoring unsolicited INQUIRY_CANCEL" in guard
        test = Path(work) / "replay.cc"
        test.write_text(r'''
#include <cassert>
#include <cstdint>
#include <initializer_list>
#include <optional>
#include <string>
#include <vector>

enum class EventCode { COMMAND_COMPLETE = 0x0e };
enum class OpCode { NONE = 0, INQUIRY_CANCEL = 0x0402, RESET = 0x0c03 };
enum class ErrorCode { SUCCESS = 0 };
struct EventView {
  std::vector<uint8_t> bytes;
  bool IsValid() const { return bytes.size() >= 2 && bytes.size() == 2u + bytes[1]; }
  EventCode GetEventCode() const { return static_cast<EventCode>(bytes[0]); }
};
struct CommandCompleteView {
  EventView event;
  static CommandCompleteView Create(EventView event) { return {event}; }
  bool IsValid() const {
    return event.IsValid() && event.GetEventCode() == EventCode::COMMAND_COMPLETE &&
           event.bytes.size() >= 5;
  }
  OpCode GetCommandOpCode() const {
    return static_cast<OpCode>(event.bytes[3] | (event.bytes[4] << 8));
  }
};
struct InquiryCancelCompleteView {
  CommandCompleteView command;
  static InquiryCancelCompleteView Create(CommandCompleteView complete) { return {complete}; }
  bool IsValid() const {
    return command.IsValid() && command.GetCommandOpCode() == OpCode::INQUIRY_CANCEL &&
           command.event.bytes.size() == 6;
  }
  ErrorCode GetStatus() const { return static_cast<ErrorCode>(command.event.bytes[5]); }
};
namespace os {
std::optional<std::string> device = "Walnut", model = "Lenovo CD-3L501F";
std::optional<std::string> GetSystemProperty(const std::string& name) {
  if (name == "ro.product.vendor.device") return device;
  if (name == "ro.product.vendor.model") return model;
  return {};
}
}

#define ASSERT(x) assert(x)
#define LOG_WARN(...) ++ignored

struct Replay {
  OpCode waiting_command_;
  int ignored = 0;
  int forwarded = 0;
  void Feed(EventView event) {
    ASSERT(event.IsValid());
''' + guard + r'''
    ++forwarded;
  }
};

void Check(OpCode waiting, std::initializer_list<uint8_t> event, bool ignored) {
  Replay stack{waiting};
  stack.Feed({event});
  assert(stack.ignored == static_cast<int>(ignored));
  assert(stack.forwarded == static_cast<int>(!ignored));
  assert(stack.waiting_command_ == waiting);
}

int main() {
  const auto cancel = {uint8_t{0x0e}, uint8_t{4}, uint8_t{1}, uint8_t{2}, uint8_t{4}, uint8_t{0}};
  Check(OpCode::NONE, cancel, true);
  Check(OpCode::RESET, cancel, true);
  Check(OpCode::INQUIRY_CANCEL, cancel, false);
  Check(OpCode::RESET, {0x0e, 4, 1, 3, 0x0c, 0}, false);
  Check(OpCode::NONE, {0x0e, 4, 1, 2, 4, 0x0c}, false);
  Check(OpCode::NONE, {0x0e, 3, 1, 2, 4}, false);
  Check(OpCode::NONE, {0x0f, 4, 0, 1, 2, 4}, false);
  Check(OpCode::NONE, {0x01, 1, 0}, false);
  os::model = "Other";
  Check(OpCode::NONE, cancel, false);
  os::model = "Lenovo CD-3L501F";
  os::device = "Other";
  Check(OpCode::NONE, cancel, false);
  os::device.reset();
  Check(OpCode::NONE, cancel, false);
}
''')
        executable = Path(work) / "replay"
        subprocess.run(
            [os.environ.get("CXX", "c++"), "-std=c++17", "-Wall", "-Wextra", "-Werror",
             str(test), "-o", str(executable)], check=True
        )
        subprocess.run([str(executable)], check=True)
        print("Patch applies; 11 HCI guard replay cases passed.")


if __name__ == "__main__":
    main()
