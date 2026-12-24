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
import com.quantumai.customer.service.UserActivationService;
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

    @Transactional
    @Operation(summary = "Handle Stripe Webhook", description = "Endpoint to handle stripe webhook")
    @PostMapping("/webhook")
    public ResponseEntity<String> handleStripeWebhook(
            HttpServletRequest request,
            @RequestHeader("Stripe-Signature") String sigHeader) throws IOException {

        byte[] payloadBytes = request.getInputStream().readAllBytes();
        String payload = new String(payloadBytes, StandardCharsets.UTF_8);

        Event event;
        log.info("Stripe webhook received");
        try {
            event = constructVerifiedEvent(payload, sigHeader);
        } catch (SignatureVerificationException e) {
            log.error(
                    "Webhook signature failed. Set stripe.webhook.endpoint (or STRIPE_WEBHOOK_SECRET) to the "
                            + "whsec_... printed by the active `stripe listen` command, then restart the app. {}",
                    e.getMessage());
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("Invalid signature");
        }
        log.info("EVENT------->{}", event.getType());

        // Handle invoice.payment_succeeded (used for both subscription creation and renewal)
        if ("invoice.payment_succeeded".equals(event.getType())) {
            log.info("------------------------>Inside Payment Succeeded. New Subscription");
            log.info("------------------------>Object {}",event.getObject());

            Invoice invoice = (Invoice) event.getDataObjectDeserializer()
                    .getObject().orElse(null);
            log.info("Invoice data : {}",invoice);
            if(invoice==null){
                String dataObjectJson = event.getData().getObject().toJson();
                invoice = Invoice.GSON.fromJson(dataObjectJson, Invoice.class);
                log.info("Invoice data : {}",invoice);

            }

                String billingReason = invoice.getBillingReason();
                String customerId = invoice.getCustomer();
                String subscriptionId = invoice.getSubscription();
                String paymentIntent=invoice.getPaymentIntent();
                log.info("Billing Reason------->"+billingReason);
                if ("subscription_create".equals(billingReason)) {
                    // FIRST recurring payment for a new subscription
                    // TODO: Update your database, activate subscription, notify user, etc.
                    log.info("Inside Subscription Create CustomerId->: {}",customerId);
//                    Optional<CustomerStripeDetails> optionalStripeDetail=customerStripeDetailsRepository.findByCustomerId(customerId);
//                    log.info("optionalStripeDetail->: {}",optionalStripeDetail.isPresent());

                        log.info("Inside optionalStripeDetail Present");
                        List<Subscription> subscriptionList=subscriptionRepository.findByStripeSubscriptionId(subscriptionId);
                        Optional <Payment> optionalPayment=paymentRepository.findByPaymentIntentId(paymentIntent);
                        Optional<Subscription> optionalSubscriptionActive=subscriptionList.stream().filter((data)->data.getStatus().equals(SubscriptionEnum.PENDING)).findFirst();
                        optionalSubscriptionActive.ifPresent((data)->log.info("-->optionalSubscriptionActive data: {}",data.toString()));

                        if(optionalSubscriptionActive.isPresent()){
                            Subscription subscription=optionalSubscriptionActive.get();
                            Optional<Subscription> currActiveSubscription=subscriptionRepository.findByCompanyIdAndStatus(subscription.getCompanyId(),SubscriptionEnum.ACTIVE);
                            if(currActiveSubscription.isEmpty()) {
                                subscription.setStatus(SubscriptionEnum.ACTIVE);
                                subscriptionRepository.save(subscription);
                                log.info("Webhook Subscription Created And Subscription for Company {} is Changed to Active",subscription.getCompanyId());
//                                int affectedUser=userActivationService.updateActiveUsersBySubscription(subscription.getCompanyId(),subscription.getPerson());
//                                log.info("{} Users Status activated",affectedUser);
                            }


                        }
                        if(optionalPayment.isPresent()){
                            Payment myPayment=optionalPayment.get();
                            myPayment.setPaymentStatus(PaymentStatus.PAID);

                            paymentRepository.save(myPayment);
                            log.info("Webhook Subscription Created And Payment for Company {} is Changed to Paid",myPayment.getCompanyId());
                            optionalSubscriptionActive.ifPresent((data)->{
//                                int affectedUser=userActivationService.updateActiveUsersBySubscription(data.getCompanyId(),data.getPerson());
//                                log.info("{} Users Status activated",affectedUser);
                            });



                        }


                } else if ("subscription_cycle".equals(billingReason)) {
                    // RENEWAL payment for existing subscription
                    log.info("------->Subscription Cycle New Cycle update");
                    // TODO: Update your database, extend subscription, notify user, etc.
                        /// ////////////
                        //Since it is subscription cycle no explicit payment is being added
                        /// ////////////

//                        if(optionalSubscription.isPresent()){
//                            Subscription subscription=optionalSubscription.get();
//                            subscription.setStatus(SubscriptionEnum.ACTIVE);
//                            log.info("Webhook Subscription Billing Updated And Subscription for Company {} is Changed to Active",subscription.getCompanyId());
//                            subscriptionRepository.save(subscription);
//                        }
                        List<Subscription> subscriptionlist=subscriptionRepository.findByStripeSubscriptionId(subscriptionId);
                        Optional <Payment> optionalPayment=paymentRepository.findByPaymentIntentId(paymentIntent);
                        Optional<Subscription> activeSubscription=subscriptionlist.stream().filter((data)->data.getStatus().equals(SubscriptionEnum.ACTIVE)).findFirst();
                        Optional<Subscription> upcomingSubscription=subscriptionlist.stream().filter((data)->data.getStatus().equals(SubscriptionEnum.UPCOMING)).findFirst();

                    if(upcomingSubscription.isPresent()){
                            log.info("Subscription Found in Cycle Update");
                            Subscription upcomSubscription=upcomingSubscription.get();
                        upcomSubscription.setStatus(SubscriptionEnum.ACTIVE);

                            subscriptionRepository.save(upcomSubscription);


                        Subscription currSubscription=activeSubscription.get();
                        currSubscription.setStatus(SubscriptionEnum.EXPIRED);

                        subscriptionRepository.save(currSubscription);


                            log.info("Webhook Subscription With Upcoming Billing Changed And Subscription for Company {} is Changed to Active",currSubscription.getCompanyId());
//                        int affectedUser=userActivationService.updateActiveUsersBySubscription(upcomSubscription.getCompanyId(),upcomSubscription.getPerson());
//                        log.info("{} Users Status activated",affectedUser);
                        }
                    else{
                        Subscription currSubscription=activeSubscription.get();
                        currSubscription.setStatus(SubscriptionEnum.EXPIRED);
                        subscriptionRepository.save(currSubscription);
                        Subscription subscription;
                        String planName=currSubscription.getSubscriptionName();
                        if(currSubscription.getSubscriptionName().trim().isEmpty()||currSubscription.getSubscriptionName().trim().isBlank()){
                            planName="Growth";
                        }
                        if(currSubscription.getSubscriptionPlan().equals(SubscriptionPlan.MONTHLY)) {
                            subscription = new Subscription(null, currSubscription.getCompanyId(), SubscriptionEnum.ACTIVE, currSubscription.getPlan(), currSubscription.getPerson(), LocalDate.now(), LocalDate.now().plusMonths(1),currSubscription.getSubscriptionPlan(),currSubscription.getAmount(),currSubscription.getStripeSubscriptionId(),currSubscription.getStripeCustomerId(),planName);
                        }
                        else{
                            subscription = new Subscription(null, currSubscription.getCompanyId(), SubscriptionEnum.ACTIVE, currSubscription.getPlan(), currSubscription.getPerson(), LocalDate.now(), LocalDate.now().plusYears(1),currSubscription.getSubscriptionPlan(),currSubscription.getAmount(),currSubscription.getStripeSubscriptionId(),currSubscription.getStripeCustomerId(),planName);

                        }
                        log.info("New Subscription Details : {}",subscription);
                        subscriptionRepository.save(subscription);
                        log.info("Webhook Subscription With Upcoming Billing Same And Subscription for Company {} is Changed to Active",currSubscription.getCompanyId());
//                        int affectedUser=userActivationService.updateActiveUsersBySubscription(subscription.getCompanyId(),subscription.getPerson());
//                        log.info("{} Users Status activated",affectedUser);


                    }
                        if(optionalPayment.isPresent()){
                            Payment myPayment=optionalPayment.get();
                            myPayment.setPaymentStatus(PaymentStatus.PAID);

                            paymentRepository.save(myPayment);
                            log.info("Webhook Subscription Created And Payment for Company {} is Changed to Paid",myPayment.getCompanyId());

                        }

                } else {
                    // Handle other invoice payment success logic (optional)
                }

        }
        else if("payment_intent.succeeded".equals(event.getType())){
            log.info("------------------------>Object11 {}",event.getData());
            log.info("------------------------>Object22 {}",event.getData().getObject().toJson());
            JsonObject obj = JsonParser.parseString(event.getData().getObject().toJson()).getAsJsonObject();
            String paymentIntentId = obj.get("id").getAsString();
            log.info("------------------------>pyamentId {}",paymentIntentId);


//                String paymentIntentId = event.getId(); // <-- This is your paymentIntentId
                log.info("PaymentIntent ID: {}", paymentIntentId);

                Optional<Payment> payment=paymentRepository.findByPaymentIntentId(paymentIntentId);
                payment.ifPresent((data)->{
                    if (data.getUpcomingSubscriptionId() != null) {
                        paymentService.settlePayment(data, true);
                        return;
                    }
                    data.setPaymentStatus(PaymentStatus.PAID);
                    paymentRepository.save(data);

                    Optional<Subscription> currSubscription =
                        subscriptionRepository.findByCompanyIdAndStatus(
                            data.getCompanyId(), SubscriptionEnum.ACTIVE);
                    Optional<Subscription> pendingSubscription =
                        subscriptionRepository.findByCompanyIdAndStatus(
                            data.getCompanyId(), SubscriptionEnum.PENDING);
                    pendingSubscription.ifPresent(subsc -> {
                      currSubscription.ifPresent(curr -> {
                        subsc.setSubscriptionDate(curr.getSubscriptionDate());
                        subsc.setExpiryDate(curr.getExpiryDate());
                        if (curr.getStripeSubscriptionId() != null) {
                          subsc.setStripeSubscriptionId(curr.getStripeSubscriptionId());
                        }
                        subscriptionRepository.delete(curr);
                      });
                      subsc.setStatus(SubscriptionEnum.ACTIVE);
                      subscriptionRepository.save(subsc);
                    });
                });


        }
        else if ("payment_intent.payment_failed".equals(event.getType())) {
            JsonObject obj = JsonParser.parseString(event.getData().getObject().toJson()).getAsJsonObject();
            paymentRepository.findByPaymentIntentId(obj.get("id").getAsString())
                    .filter(data -> data.getUpcomingSubscriptionId() != null)
                    .ifPresent(data -> paymentService.settlePayment(data, false));
        }
        // Handle invoice.payment_failed
        else if ("invoice.payment_failed".equals(event.getType())) {
            Invoice invoice = (Invoice) event.getDataObjectDeserializer()
                    .getObject().orElse(null);
            if (invoice != null) {
                String customerId = invoice.getCustomer();
                String subscriptionId = invoice.getSubscription();
                // TODO: Mark subscription as past_due, notify customer, retry logic, etc.
                Optional<CustomerStripeDetails> optionalStripeDetail=customerStripeDetailsRepository.findByCustomerId(customerId);
                if(optionalStripeDetail.isPresent()){
                    Optional<Subscription> optionalSubscription=subscriptionRepository.findByCompanyIdAndStatus(optionalStripeDetail.get().getCompanyId(), SubscriptionEnum.PENDING);
                    List<Payment> paymentList=paymentRepository.findByCompanyIdAndPaymentStatusOrderByTransactionDateDesc(optionalStripeDetail.get().getCompanyId(), PaymentStatus.PENDING);
                    if(optionalSubscription.isPresent()){
                        Subscription subscription=optionalSubscription.get();
                        subscription.setStatus(SubscriptionEnum.EXPIRED);
                        log.info("Webhook Subscription Failed And Subscription for Company {} is Changed to EXPIRED",subscription.getCompanyId());
                        subscriptionRepository.save(subscription);
                    }
                    if(!paymentList.isEmpty()){
                        Payment myPayment=paymentList.get(0);
                        myPayment.setPaymentStatus(PaymentStatus.FAILED);

                        paymentRepository.save(myPayment);
                        log.info("Webhook Subscription Failed And Payment for Company {} is Changed to FAILED",myPayment.getCompanyId());
                    }
                }
            }
        }

        return ResponseEntity.ok("Received");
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