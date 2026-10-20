package com.quantumai.customer.jackson;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.quantumai.customer.context.CompanyTimeZoneContext;
import com.quantumai.customer.util.CompanyTimeZoneUtils;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** Serializes UTC LocalDateTime as company-local time for UI. */
public class CompanyLocalDateTimeSerializer extends JsonSerializer<LocalDateTime> {

  private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

  @Override
  public void serialize(LocalDateTime value, JsonGenerator gen, SerializerProvider serializers)
      throws IOException {
    if (value == null) {
      gen.writeNull();
      return;
    }
    LocalDateTime local = CompanyTimeZoneUtils.toCompanyLocal(value, CompanyTimeZoneContext.get());
    gen.writeString(FORMATTER.format(local));
  }
}
