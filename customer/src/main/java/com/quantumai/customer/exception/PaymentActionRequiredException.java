package com.quantumai.customer.exception;

/** Indicates that Stripe requires the customer to complete an authentication step. */
public class PaymentActionRequiredException extends Exception {
  private final String clientSecret;
  private final String paymentIntentId;

  public PaymentActionRequiredException(String message, String clientSecret, String paymentIntentId) {
    super(message);
    this.clientSecret = clientSecret;
    this.paymentIntentId = paymentIntentId;
  }

  public String getClientSecret() {
    return clientSecret;
  }

  public String getPaymentIntentId() {
    return paymentIntentId;
  }
}
