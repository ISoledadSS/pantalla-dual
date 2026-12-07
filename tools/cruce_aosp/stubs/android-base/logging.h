// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <cstdlib>
#include <iostream>
#include <sstream>
namespace android { namespace base {
struct LogLine {
  std::ostringstream s; bool fatal;
  explicit LogLine(bool f) : fatal(f) {}
  ~LogLine() { std::cerr << s.str() << std::endl; if (fatal) std::abort(); }
  template <typename T> LogLine& operator<<(const T& v) { s << v; return *this; }
};
}}
#define LOG(sev) ::android::base::LogLine(std::string(#sev) == "FATAL")
#define PLOG(sev) LOG(sev)
#define VLOG(x) if (false) ::android::base::LogLine(false)
#define CHECK(c) if (!(c)) ::android::base::LogLine(true) << "CHECK failed: " #c " "
#define CHECK_EQ(a, b) CHECK((a) == (b))
#define CHECK_NE(a, b) CHECK((a) != (b))
#define CHECK_GT(a, b) CHECK((a) > (b))
#define CHECK_GE(a, b) CHECK((a) >= (b))
#define CHECK_LE(a, b) CHECK((a) <= (b))
#define CHECK_LT(a, b) CHECK((a) < (b))
#define DCHECK(c) CHECK(c)
