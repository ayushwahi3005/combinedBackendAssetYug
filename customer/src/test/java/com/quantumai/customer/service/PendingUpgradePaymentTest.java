package com.quantumai.customer.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.quantumai.customer.entity.*;
import com.quantumai.customer.exception.PaymentPendingException;
import com.quantumai.customer.repository.*;
import com.stripe.model.PaymentIntent;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

class PendingUpgradePaymentTest {

  private final SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
  private final PaymentRepository payments = mock(PaymentRepository.class);
  private final PaymentService service = new PaymentService(mock(StripeService.class));
  private final Payment payment = new Payment();
  private final Subscription upcoming = new Subscription();
  private final Subscription current = new Subscription();

  @BeforeEach
  void setUp() {
    ReflectionTestUtils.setField(service, "subscriptionRepository", subscriptions);
    ReflectionTestUtils.setField(service, "paymentRepository", payments);
    ReflectionTestUtils.setField(
        service, "customerStripeDetailsRepository", mock(CustomerStripeDetailsRepository.class));
    payment.setCompanyId(1L);
    payment.setPaymentStatus(PaymentStatus.PENDING);
    payment.setPaymentIntentId("pi_1");
    payment.setUpcomingSubscriptionId("up");
    upcoming.setStatus(SubscriptionEnum.UPCOMING);
    current.setStatus(SubscriptionEnum.ACTIVE);
    when(subscriptions.findById("up")).thenReturn(Optional.of(upcoming));
    when(subscriptions.findByCompanyIdAndStatus(1L, SubscriptionEnum.ACTIVE))
        .thenReturn(Optional.of(current));
    when(payments.findByCompanyIdAndPaymentStatusOrderByTransactionDateDesc(
            1L, PaymentStatus.PENDING))
        .thenReturn(List.of(payment));
  }

  private void startWithStripeStatus(String status) throws Exception {
    PaymentIntent intent = mock(PaymentIntent.class);
    when(intent.getStatus()).thenReturn(status);
    try (MockedStatic<PaymentIntent> stripe = mockStatic(PaymentIntent.class)) {
      stripe.when(() -> PaymentIntent.retrieve("pi_1")).thenReturn(intent);
      service.startUpcomingSubscriptionStripe(1L, "Acme", "a@acme.test");
      stripe.verify(() -> PaymentIntent.create(any(com.stripe.param.PaymentIntentCreateParams.class)), never());
    }
  }

  @Test
  void startIsRejectedWhilePaymentIsProcessing() {
    assertThrows(PaymentPendingException.class, () -> startWithStripeStatus("processing"));
    assertEquals(PaymentStatus.PENDING, payment.getPaymentStatus());
    assertEquals(SubscriptionEnum.UPCOMING, upcoming.getStatus());
  }

  @Test
  void succeededPaymentStartsUpcomingAndRemovesCurrent() throws Exception {
    startWithStripeStatus("succeeded");
    assertEquals(PaymentStatus.PAID, payment.getPaymentStatus());
    assertEquals(SubscriptionEnum.ACTIVE, upcoming.getStatus());
    verify(subscriptions).delete(current);
  }

  @Test
  void failedPaymentKeepsUpcomingForRetry() {
    service.settlePayment(payment, false);
    assertEquals(PaymentStatus.FAILED, payment.getPaymentStatus());
    assertEquals(SubscriptionEnum.UPCOMING, upcoming.getStatus());
    verify(subscriptions, never()).delete(any());
  }
}
