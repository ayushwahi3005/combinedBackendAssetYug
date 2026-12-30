package com.quantumai.customer.entity;

import java.time.LocalDateTime;

import com.quantumai.customer.entity.enums.SubscriptionName;
import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@Document
public class Payment {

  @Id private String id;

  private String paymentId;

  private Double amount;

  private String currency;

  private PaymentStatus paymentStatus;

  private String cardholderName;

  private Long last4digit;

  private String cardProvider;

  private LocalDateTime transactionDate;

  private PaymentType paymentType; // e.g., CREDIT_CARD, DEBIT_CARD

  private String description;

  private SubscriptionPlan planSelected;

  private SubscriptionName subscriptionName;

  private Long companyId;

  private Integer person;

  private LocalDateTime startDate;

  private LocalDateTime endDate;

  private String paymentIntentId;
  private String chargeId;
  private String invoiceId;

  /** Stripe subscription associated with the payment, when applicable. */
  private String stripeSubscriptionId;

  /** Upcoming subscription record to activate after an immediate change payment succeeds. */
  private String targetSubscriptionId;

  /** Prevents a repeated webhook from applying the same subscription change twice. */
  private Boolean subscriptionChangeApplied;

  private String createdBy;
  private String lastUpdatedBy;
}
