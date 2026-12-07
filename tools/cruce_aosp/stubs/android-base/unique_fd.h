// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <unistd.h>
namespace android { namespace base {
class unique_fd {
 public:
  unique_fd() = default;
  explicit unique_fd(int fd) : fd_(fd) {}
  ~unique_fd() { reset(); }
  unique_fd(unique_fd&& o) : fd_(o.release()) {}
  unique_fd& operator=(unique_fd&& o) { reset(o.release()); return *this; }
  int get() const { return fd_; }
  operator int() const { return fd_; }
  void reset(int fd = -1) { if (fd_ >= 0) ::close(fd_); fd_ = fd; }
  int release() { int f = fd_; fd_ = -1; return f; }
  bool ok() const { return fd_ >= 0; }
 private:
  int fd_ = -1;
};
class borrowed_fd {
 public:
  borrowed_fd(int fd) : fd_(fd) {}
  borrowed_fd(const unique_fd& u) : fd_(u.get()) {}
  int get() const { return fd_; }
 private:
  int fd_;
};
}}
