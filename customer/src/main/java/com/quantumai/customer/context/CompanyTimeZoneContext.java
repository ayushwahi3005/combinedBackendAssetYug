package com.quantumai.customer.context;

import java.time.ZoneId;
import java.time.ZoneOffset;

/** Per-request company timezone for JSON serialization. */
public final class CompanyTimeZoneContext {

  private static final ThreadLocal<ZoneId> ZONE = new ThreadLocal<>();

  private CompanyTimeZoneContext() {}

  public static void set(ZoneId zoneId) {
    ZONE.set(zoneId != null ? zoneId : ZoneOffset.UTC);
  }

  public static ZoneId get() {
    ZoneId zone = ZONE.get();
    return zone != null ? zone : ZoneOffset.UTC;
  }

  public static void clear() {
    ZONE.remove();
  }
}
