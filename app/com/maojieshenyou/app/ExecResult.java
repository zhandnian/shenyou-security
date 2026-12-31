package com.maojieshenyou.app;

/** 统一特权执行结果，避免再用空字符串同时表示成功无输出、失败、超时和未执行。 */
public final class ExecResult {
  public final String channel;
  public final String stdout;
  public final String stderr;
  public final String error;
  public final int exitCode;
  public final boolean completed;
  public final boolean timedOut;
  public final boolean blocked;

  public ExecResult(
      String channel,
      String stdout,
      String stderr,
      String error,
      int exitCode,
      boolean completed,
      boolean timedOut,
      boolean blocked) {
    this.channel = channel == null ? "" : channel;
    this.stdout = stdout == null ? "" : stdout;
    this.stderr = stderr == null ? "" : stderr;
    this.error = error == null ? "" : error;
    this.exitCode = exitCode;
    this.completed = completed;
    this.timedOut = timedOut;
    this.blocked = blocked;
  }

  public static ExecResult failure(String channel, String error) {
    return new ExecResult(channel, "", "", error, -1, false, false, false);
  }

  public boolean success() {
    if (!completed || timedOut || blocked) return false;
    return exitCode == 0 || exitCode == -1;
  }
}
