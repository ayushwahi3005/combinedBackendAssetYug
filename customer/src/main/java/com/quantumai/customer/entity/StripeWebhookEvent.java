package com.quantumai.customer.entity;

import java.time.LocalDateTime;
import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** Records processed Stripe event IDs so webhook retries cannot renew twice. */
@Data
@Document(collection = "stripe_webhook_events")
public class StripeWebhookEvent {
  @Id private String id;
  private String eventType;
  private LocalDateTime processedAt;
}
