package local.pocketchat;

import java.util.concurrent.ThreadLocalRandom;

final class LinkRetry {
  private static final long[] STEPS = {2000, 4000, 8000, 16000, 30000, 60000};

  static long delayMillis(int attempt) {
    long ceiling = STEPS[Math.max(0, Math.min(attempt, STEPS.length - 1))];
    return ThreadLocalRandom.current().nextLong(ceiling * 4 / 5, ceiling + 1);
  }
}
