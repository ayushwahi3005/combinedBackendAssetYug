package com.quantumai.customer.config;

import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.quantumai.customer.jackson.CompanyLocalDateTimeSerializer;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.data.convert.ReadingConverter;
import org.springframework.data.convert.WritingConverter;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;

/**
 * Minimal timezone wiring:
 * - MongoDB: LocalDateTime stored/read as UTC
 * - API responses: LocalDateTime converted to company timeZone for UI
 * - Request bodies / existing writes: unchanged
 */
@Configuration
public class CompanyTimeZoneConfig {

  @Bean
  public Jackson2ObjectMapperBuilderCustomizer companyTimeZoneJacksonCustomizer() {
    return builder -> {
      // Keep JavaTimeModule for LocalDate, Instant, etc. Only override LocalDateTime.
      builder.modules(new JavaTimeModule());
      builder.serializerByType(LocalDateTime.class, new CompanyLocalDateTimeSerializer());
    };
  }

  @Bean
  public MongoCustomConversions mongoCustomConversions() {
    return new MongoCustomConversions(List.of(
        new LocalDateTimeWriteConverter(),
        new LocalDateTimeReadConverter()));
  }

  @WritingConverter
  static class LocalDateTimeWriteConverter implements Converter<LocalDateTime, Date> {
    @Override
    public Date convert(LocalDateTime source) {
      return Date.from(source.atZone(ZoneOffset.UTC).toInstant());
    }
  }

  @ReadingConverter
  static class LocalDateTimeReadConverter implements Converter<Date, LocalDateTime> {
    @Override
    public LocalDateTime convert(Date source) {
      return LocalDateTime.ofInstant(source.toInstant(), ZoneOffset.UTC);
    }
  }
}
