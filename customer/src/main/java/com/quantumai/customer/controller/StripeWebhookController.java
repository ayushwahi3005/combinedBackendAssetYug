package com.quantumai.customer.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;


import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.quantumai.customer.entity.*;
import com.quantumai.customer.repository.CustomerStripeDetailsRepository;
import com.quantumai.customer.repository.PaymentRepository;
import com.quantumai.customer.repository.SubscriptionRepository;
import com.quantumai.customer.service.PaymentService;
import com.quantumai.customer.repository.StripeWebhookEventRepository;
import com.quantumai.customer.service.UserActivationService;
import com.quantumai.customer.service.PaymentService;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.model.Event;
import com.stripe.model.Invoice;
import com.stripe.net.Webhook;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@RestController
@RequestMapping("/stripe")
@Slf4j
@Tag(name = "StripeWebhook", description = "StripeWebhook Management API")
public class StripeWebhookController {

    // Must not be static; Spring does not inject into static fields.
    @Value("${stripe.webhook.endpoint}")
    private String endpointSecret;

    @Autowired
    private CustomerStripeDetailsRepository customerStripeDetailsRepository;

    @Autowired
    private SubscriptionRepository subscriptionRepository;

    @Autowired private PaymentRepository paymentRepository;

    @Autowired private UserActivationService userActivationService;

    @Autowired private PaymentService paymentService;

    @Autowired private StripeWebhookEventRepository stripeWebhookEventRepository;

    @Transactional
    @Operation(summary = "Handle Stripe Webhook", description = "Endpoint to handle stripe webhook")
    @PostMapping("/webhook")
    public ResponseEntity<String> handleStripeWebhook(
            HttpServletRequest request,
            @RequestHeader("Stripe-Signature") String sigHeader) throws IOException {

        byte[] payloadBytes = request.getInputStream().readAllBytes();
        String payload = new String(payloadBytes, StandardCharsets.UTF_8);

        Event event;
        try {
            event = constructVerifiedEvent(payload, sigHeader);
        } catch (SignatureVerificationException e) {
            log.error("Stripe webhook signature verification failed: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("Invalid signature");
        }

        if (stripeWebhookEventRepository.existsById(event.getId())) {
            log.info("Ignoring duplicate Stripe event id={} type={}", event.getId(), event.getType());
            return ResponseEntity.ok("Already processed");
        }

        log.info("Processing Stripe event id={} type={}", event.getId(), event.getType());

        if ("payment_intent.succeeded".equals(event.getType())) {
            JsonObject object =
                    JsonParser.parseString(event.getData().getObject().toJson()).getAsJsonObject();
            String paymentIntentId = object.get("id").getAsString();
            Optional<Payment> paymentOptional =
                    paymentRepository.findByPaymentIntentId(paymentIntentId);

            if (paymentOptional.isPresent()) {
                Payment payment = paymentOptional.get();
                payment.setPaymentStatus(PaymentStatus.PAID);
                paymentRepository.save(payment);

                if ("Immediate subscription change".equals(payment.getDescription())) {
                    paymentService.completeImmediateSubscriptionChange(payment);
                } else {
                    activatePendingSubscriptionForPayment(payment);
                }
            } else {
                log.error("No Payment row found for successful PaymentIntent {}", paymentIntentId);
            }
        } else if ("payment_intent.payment_failed".equals(event.getType())) {
            JsonObject object =
                    JsonParser.parseString(event.getData().getObject().toJson()).getAsJsonObject();
            String paymentIntentId = object.get("id").getAsString();
            paymentRepository.findByPaymentIntentId(paymentIntentId).ifPresent(payment -> {
                payment.setPaymentStatus(PaymentStatus.FAILED);
                paymentRepository.save(payment);
                if (payment.getStripeSubscriptionId() != null) {
                    subscriptionRepository.findByStripeSubscriptionId(payment.getStripeSubscriptionId()).stream()
                            .filter(subscription -> subscription.getStatus() == SubscriptionEnum.PENDING)
                            .findFirst()
                            .ifPresent(subscription -> {
                                subscription.setStatus(SubscriptionEnum.FAILED);
                                subscriptionRepository.save(subscription);
                            });
                }
            });
            log.warn("Stripe PaymentIntent failed: {}", paymentIntentId);
        } else if ("invoice.payment_succeeded".equals(event.getType())) {
            Invoice invoice = deserializeInvoice(event);
            if (invoice == null) {
                log.error("Could not deserialize invoice.payment_succeeded event {}", event.getId());
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Invoice could not be read");
            }

            String subscriptionId = invoice.getSubscription();
            String paymentIntentId = invoice.getPaymentIntent();

            if (paymentIntentId != null) {
                paymentRepository.findByPaymentIntentId(paymentIntentId).ifPresent(payment -> {
                    payment.setPaymentStatus(PaymentStatus.PAID);
                    paymentRepository.save(payment);
                    if ("Immediate subscription change".equals(payment.getDescription())) {
                        paymentService.completeImmediateSubscriptionChange(payment);
                    }
                });
            }

            if ("subscription_create".equals(invoice.getBillingReason())) {
                activatePendingSubscription(subscriptionId);
            } else if ("subscription_cycle".equals(invoice.getBillingReason())) {
                applySubscriptionRenewal(subscriptionId);
            } else {
                log.info("Ignoring invoice success with billing reason={}", invoice.getBillingReason());
            }
        } else if ("invoice.payment_failed".equals(event.getType())) {
            Invoice invoice = deserializeInvoice(event);
            if (invoice == null) {
                log.error("Could not deserialize invoice.payment_failed event {}", event.getId());
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Invoice could not be read");
            }

            String subscriptionId = invoice.getSubscription();
            String paymentIntentId = invoice.getPaymentIntent();

            if (paymentIntentId != null) {
                paymentRepository.findByPaymentIntentId(paymentIntentId).ifPresent(payment -> {
                    payment.setPaymentStatus(PaymentStatus.FAILED);
                    paymentRepository.save(payment);
                });
            }

            if (subscriptionId != null) {
                subscriptionRepository.findByStripeSubscriptionId(subscriptionId).stream()
                        .filter(subscription -> subscription.getStatus() == SubscriptionEnum.PENDING)
                        .findFirst()
                        .ifPresent(subscription -> {
                            subscription.setStatus(SubscriptionEnum.FAILED);
                            subscriptionRepository.save(subscription);
                        });
            }
            log.warn("Stripe invoice payment failed. subscriptionId={}, paymentIntentId={}",
                    subscriptionId, paymentIntentId);
        } else {
            log.debug("Stripe event {} is not handled by this endpoint", event.getType());
        }

        StripeWebhookEvent processed = new StripeWebhookEvent();
        processed.setId(event.getId());
        processed.setEventType(event.getType());
        processed.setProcessedAt(java.time.LocalDateTime.now());
        stripeWebhookEventRepository.save(processed);

        return ResponseEntity.ok("Received");
    }

    private Invoice deserializeInvoice(Event event) {
        try {
            Invoice invoice = event.getDataObjectDeserializer().getObject()
                    .filter(Invoice.class::isInstance)
                    .map(Invoice.class::cast)
                    .orElse(null);
            if (invoice != null) {
                return invoice;
            }
            return Invoice.GSON.fromJson(event.getData().getObject().toJson(), Invoice.class);
        } catch (Exception ex) {
            log.error("Invoice deserialization failed for event {}: {}", event.getId(), ex.getMessage(), ex);
            return null;
        }
    }

    private void activatePendingSubscriptionForPayment(Payment payment) {
        if (payment.getStripeSubscriptionId() != null) {
            activatePendingSubscription(payment.getStripeSubscriptionId());
            return;
        }
        subscriptionRepository.findByCompanyIdAndStatus(
                payment.getCompanyId(), SubscriptionEnum.PENDING).ifPresent(pending -> {
            Optional<Subscription> current =
                    subscriptionRepository.findByCompanyIdAndStatus(
                            payment.getCompanyId(), SubscriptionEnum.ACTIVE);
            current.filter(active -> !active.getId().equals(pending.getId())).ifPresent(active -> {
                active.setStatus(SubscriptionEnum.EXPIRED);
                subscriptionRepository.save(active);
            });
            pending.setStatus(SubscriptionEnum.ACTIVE);
            subscriptionRepository.save(pending);
        });
    }

    private void activatePendingSubscription(String stripeSubscriptionId) {
        if (stripeSubscriptionId == null) {
            log.warn("Cannot activate pending subscription: Stripe subscription ID is missing");
            return;
        }
        subscriptionRepository.findByStripeSubscriptionId(stripeSubscriptionId).stream()
                .filter(subscription -> subscription.getStatus() == SubscriptionEnum.PENDING)
                .findFirst()
                .ifPresent(pending -> {
                    Optional<Subscription> current =
                            subscriptionRepository.findByCompanyIdAndStatus(
                                    pending.getCompanyId(), SubscriptionEnum.ACTIVE);
                    current.filter(active -> !active.getId().equals(pending.getId())).ifPresent(active -> {
                        active.setStatus(SubscriptionEnum.EXPIRED);
                        subscriptionRepository.save(active);
                    });
                    pending.setStatus(SubscriptionEnum.ACTIVE);
                    subscriptionRepository.save(pending);
                    log.info("Activated subscription {} for company {} after confirmed payment",
                            pending.getId(), pending.getCompanyId());
                });
    }

    private void applySubscriptionRenewal(String stripeSubscriptionId) {
        if (stripeSubscriptionId == null) {
            log.warn("Cannot apply renewal: Stripe subscription ID is missing");
            return;
        }

        List<Subscription> matching =
                subscriptionRepository.findByStripeSubscriptionId(stripeSubscriptionId);
        Optional<Subscription> upcoming =
                matching.stream().filter(s -> s.getStatus() == SubscriptionEnum.UPCOMING).findFirst();

        if (upcoming.isPresent()) {
            Subscription next = upcoming.get();
            Optional<Subscription> current =
                    subscriptionRepository.findByCompanyIdAndStatus(
                            next.getCompanyId(), SubscriptionEnum.ACTIVE);
            current.filter(active -> !active.getId().equals(next.getId())).ifPresent(active -> {
                active.setStatus(SubscriptionEnum.EXPIRED);
                subscriptionRepository.save(active);
            });
            next.setStatus(SubscriptionEnum.ACTIVE);
            subscriptionRepository.save(next);
            log.info("Applied upcoming subscription {} for company {} at renewal",
                    next.getId(), next.getCompanyId());
            return;
        }

        Optional<Subscription> active =
                matching.stream().filter(s -> s.getStatus() == SubscriptionEnum.ACTIVE).findFirst();
        if (active.isEmpty()) {
            log.warn("No active/upcoming local subscription found for Stripe subscription {}", stripeSubscriptionId);
            return;
        }

        // Update the active record in place; duplicate Stripe event delivery is
        // separately prevented by the processed-event collection.
        Subscription current = active.get();
        if (current.getExpiryDate() != null) {
            current.setSubscriptionDate(current.getExpiryDate());
            current.setExpiryDate(
                    current.getSubscriptionPlan() == SubscriptionPlan.ANNUAL
                            ? current.getExpiryDate().plusYears(1)
                            : current.getExpiryDate().plusMonths(1));
            subscriptionRepository.save(current);
            log.info("Renewed subscription for company {} through {}",
                    current.getCompanyId(), current.getExpiryDate());
        }
    }

    /**
     * Supports one secret or comma-separated secrets (e.g. CLI + Dashboard). Payload must be raw bytes from Stripe.
     */
    private Event constructVerifiedEvent(String payload, String sigHeader)
            throws SignatureVerificationException {
        SignatureVerificationException lastFailure = null;
        for (String secret : endpointSecret.split(",")) {
            String trimmed = secret.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                return Webhook.constructEvent(payload, sigHeader, trimmed);
            } catch (SignatureVerificationException e) {
                lastFailure = e;
            }
        }
        if (lastFailure != null) {
            throw lastFailure;
        }
        throw new SignatureVerificationException("No webhook signing secret configured", sigHeader);
    }
}