package com.quantumai.customer.exception;

public class PaymentPendingException extends RuntimeException {

  public PaymentPendingException(String msg) {
    super(msg);
  }
}
