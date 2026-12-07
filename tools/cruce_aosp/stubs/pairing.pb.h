// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0
#pragma once
namespace adb { namespace proto {
struct PairingPacket {
  enum Type : int { SPAKE2_MSG = 0, PEER_INFO = 1 };
  static bool Type_IsValid(int v) { return v == 0 || v == 1; }
};
}}
