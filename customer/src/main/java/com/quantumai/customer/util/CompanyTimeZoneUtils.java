package com.quantumai.customer.util;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Minimal helpers: treat stored times as UTC and convert to company IANA timezone for UI.
 */
public final class CompanyTimeZoneUtils {

  public static final ZoneId UTC = ZoneOffset.UTC;

  private CompanyTimeZoneUtils() {}

  /** Current instant as UTC LocalDateTime for persistence (Mongo treats LocalDateTime as UTC). */
  public static LocalDateTime nowUtc() {
    return LocalDateTime.now(UTC);
  }

  public static ZoneId zoneOrUtc(String timeZone) {
    if (timeZone == null || timeZone.isBlank()) {
      return UTC;
    }
    try {
      return ZoneId.of(timeZone.trim());
    } catch (Exception e) {
      return UTC;
    }
  }

  /** UTC LocalDateTime → company-local LocalDateTime for UI. */
  public static LocalDateTime toCompanyLocal(LocalDateTime utc, String timeZone) {
    if (utc == null) {
      return null;
    }
    return utc.atZone(UTC).withZoneSameInstant(zoneOrUtc(timeZone)).toLocalDateTime();
  }

  public static LocalDateTime toCompanyLocal(LocalDateTime utc, ZoneId zoneId) {
    if (utc == null) {
      return null;
    }
    ZoneId zone = zoneId != null ? zoneId : UTC;
    return utc.atZone(UTC).withZoneSameInstant(zone).toLocalDateTime();
  }

  /** Company-local → UTC (only when you need to convert inbound UI times). */
  public static LocalDateTime toUtc(LocalDateTime companyLocal, String timeZone) {
    if (companyLocal == null) {
      return null;
    }
    return ZonedDateTime.of(companyLocal, zoneOrUtc(timeZone))
        .withZoneSameInstant(UTC)
        .toLocalDateTime();
  }

  /** e.g. {@code PDT (GMT-07:00) - America/Los_Angeles} at the given UTC instant. */
  public static String timeZoneLabel(String timeZone, LocalDateTime utcReference) {
    ZoneId zone = zoneOrUtc(timeZone);
    LocalDateTime ref = utcReference != null ? utcReference : LocalDateTime.now(UTC);
    ZonedDateTime zdt = ref.atZone(UTC).withZoneSameInstant(zone);
    String abbrev =
        zdt.format(DateTimeFormatter.ofPattern("zzz", Locale.ENGLISH));
    return abbrev + " (" + formatGmtOffset(zdt.getOffset()) + ") - " + zone.getId();
  }

  public static String timeZoneLabel(String timeZone) {
    return timeZoneLabel(timeZone, null);
  }

  private static String formatGmtOffset(ZoneOffset offset) {
    int totalSeconds = offset.getTotalSeconds();
    int hours = Math.abs(totalSeconds / 3600);
    int minutes = Math.abs((totalSeconds % 3600) / 60);
    if (totalSeconds >= 0) {
      return String.format(Locale.ROOT, "GMT+%02d:%02d", hours, minutes);
    }
    return String.format(Locale.ROOT, "GMT-%02d:%02d", hours, minutes);
  }

  /** UTC datetime formatted in company timezone (no timezone suffix). */
  public static String formatDateTimeForExport(
      LocalDateTime utc, String timeZone, DateTimeFormatter formatter) {
    if (utc == null) {
      return "";
    }
    return toCompanyLocal(utc, timeZone).format(formatter);
  }

  /** UTC date portion in company timezone (no timezone suffix). */
  public static String formatDateForExport(
      LocalDateTime utc, String timeZone, DateTimeFormatter dateFormatter) {
    if (utc == null) {
      return "";
    }
    return toCompanyLocal(utc, timeZone).format(dateFormatter);
  }

  /** UTC time portion formatted in company timezone (no timezone suffix). */
  public static String formatTimeForExport(
      LocalDateTime utc, String timeZone, DateTimeFormatter timeFormatter) {
    if (utc == null) {
      return "";
    }
    return toCompanyLocal(utc, timeZone).format(timeFormatter);
  }

  private static final DateTimeFormatter IMPORT_HISTORY_RESPONSE_FORMAT =
      DateTimeFormatter.ofPattern("MM-dd-YYYY HH:mm:ss");

  /**
   * Import history list API: company-local time plus label,
   * e.g. {@code 2026-03-25 14:30:00 PDT (GMT-07:00) - America/Los_Angeles}.
   */
  public static String formatImportHistoryDateForResponse(
      LocalDateTime utc, String timeZone) {
    if (utc == null) {
      return null;
    }
    return formatDateTimeForExport(utc, timeZone, IMPORT_HISTORY_RESPONSE_FORMAT)
        + " "
        + timeZoneLabel(timeZone, utc);
  }

}
