// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <string>
#include <vector>
namespace android { namespace base {
inline std::vector<std::string> Split(const std::string& s, const std::string& delims) {
  std::vector<std::string> out; std::string cur;
  for (char c : s) { if (delims.find(c) != std::string::npos) { out.push_back(cur); cur.clear(); } else cur += c; }
  out.push_back(cur); return out;
}
}}
