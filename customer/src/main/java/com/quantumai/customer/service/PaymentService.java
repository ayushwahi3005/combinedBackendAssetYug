package com.quantumai.customer.service;

import com.quantumai.customer.entity.*;
import com.quantumai.customer.entity.enums.SubscriptionName;
import com.quantumai.customer.exception.PlanDowngradeException;
import com.quantumai.customer.exception.PlanPersonException;
import com.quantumai.customer.exception.PaymentActionRequiredException;
import com.quantumai.customer.repository.CustomerStripeDetailsRepository;
import com.quantumai.customer.repository.PaymentRepository;
import com.quantumai.customer.repository.SubscriptionRepository;
import com.stripe.Stripe;
import com.stripe.exception.StripeException;
import com.stripe.model.*;
import com.stripe.model.Customer;
import com.stripe.model.Subscription;
import com.stripe.param.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
// Intentionally not class-level @Transactional: Stripe confirmation can trigger a
// webhook before the HTTP request returns. Each Mongo save must be committed and
// visible before the PaymentIntent is confirmed.
public class PaymentService {

  private final StripeService stripeService;

  @Value("${stripe.secret.key}")
  private String secretKey;

  @Autowired private SubscriptionRepository subscriptionRepository;

  @Autowired private CustomerStripeDetailsRepository customerStripeDetailsRepository;

  @Autowired private PaymentRepository paymentRepository;

  @Autowired private InvoiceService invoiceService;

  private final String  growthMonthlyPriceId = "price_1UJwA1DbrtjFAyfvqM29jV3C"; // Replace with your actual price ID for growth monthly
  private final String growthYearlyPriceId = "price_1UJwAYDbrtjFAyfvmw16s1M8"; // Replace with your actual price ID for growth yearly
  private final String scaleMonthlyPriceId = "price_1UJveLDbrtjFAyfvoDifD1JJ"; // Replace with your actual price ID for scale monthly
  private final String scaleYearlyPriceId = "price_1UJveuDbrtjFAyfvEOWIVwyx"; // Replace with your actual price ID for scale yearly

  private final double  growthMonthlyPrice = 19.99; // Replace with your actual price ID for growth monthly
  private final double growthYearlyPrice =216; // Replace with your actual price ID for growth yearly
  private final double scaleMonthlyPrice =24.99; // Replace with your actual price ID for scale monthly
  private final double scaleYearlyPrice =270;

  private static final BigDecimal GROWTH_MONTHLY = new BigDecimal("19.99");
  private static final BigDecimal SCALE_MONTHLY  = new BigDecimal("24.99");
  private static final BigDecimal GROWTH_YEARLY = new BigDecimal("216");
  private static final BigDecimal SCALE_YEARLY  = new BigDecimal("270");

  public PaymentService(StripeService stripeService) {
    this.stripeService = stripeService;
  }

  public String createPaymentIntent(Long amount, String currency, String name, String email)
      throws StripeException {
    String customerId = createCustomerIfNotExists(email, name);
    PaymentIntentCreateParams params =
        PaymentIntentCreateParams.builder()
            .setAmount(amount) // Amount in the smallest currency unit (e.g., cents)
            .setCurrency(currency)
            .build();

    PaymentIntent paymentIntent = PaymentIntent.create(params);
    createInvoice(customerId, amount / 100, currency, "First Subscription");
    return paymentIntent.getClientSecret(); // Return the client secret
  }


  public Subscription createSubscription(
      Long companyId,
      String paymentMethodId,
      String name,
      String email,
      SubscriptionPlan planSelected,
      Long quantity,
      Double amount,
      String cardHolderName,
      String currentPlanName)
      throws Exception {
    List<com.quantumai.customer.entity.Subscription> subscriptionList =
        subscriptionRepository.findByCompanyId(companyId);
    String priceAmountTag;

    // ✅ Check if subscription is PENDING - don't allow new subscription
    Optional<com.quantumai.customer.entity.Subscription> pendingSubscriptionOptional =
        subscriptionRepository.findByCompanyIdAndStatus(companyId, SubscriptionEnum.PENDING);

    if (pendingSubscriptionOptional.isPresent()) {
      throw new Exception("❌ Cannot create new subscription while a PENDING subscription exists. Please wait for the current subscription to be processed.");
    }
   if ("Scale".equalsIgnoreCase(currentPlanName)) {
     if (planSelected == SubscriptionPlan.MONTHLY) {
       priceAmountTag =scaleMonthlyPriceId; // Monthly plan price ID
     } else {
       priceAmountTag = scaleYearlyPriceId; // Annual plan price ID
     }
   }
   else {
     if (planSelected == SubscriptionPlan.MONTHLY) {
       priceAmountTag = growthMonthlyPriceId; // Monthly plan price ID
     } else {
       priceAmountTag = growthYearlyPriceId; // Annual plan price ID
     }
   }

    // The recurring Stripe Price is the source of truth. Do not trust the
    // amount supplied by the Angular client for subscription records/upgrade math.
    Price selectedStripePrice = Price.retrieve(priceAmountTag);
    if (selectedStripePrice.getUnitAmount() == null) {
      throw new Exception("The configured Stripe Price must have a fixed per-user unit amount.");
    }
    amount = (selectedStripePrice.getUnitAmount() / 100d) * quantity;

    if (!subscriptionList.isEmpty()) {
      Optional<com.quantumai.customer.entity.Subscription> existingSubscriptionOptional =
          subscriptionRepository.findByCompanyIdAndStatus(companyId, SubscriptionEnum.ACTIVE);
      if (existingSubscriptionOptional.isEmpty()) {
        throw new Exception("No Active Subscription");
      }
      LocalDate expiryDate = existingSubscriptionOptional.get().getExpiryDate();

      SubscriptionPlan existingPlan = existingSubscriptionOptional.get().getSubscriptionPlan();
      String existingPlanName = existingSubscriptionOptional.get().getSubscriptionName();

      Optional<CustomerStripeDetails> optionalCustomerStripeDetails =
          customerStripeDetailsRepository.findByCompanyId(companyId);
      if (currentPlanName != null && existingPlanName != null && currentPlanName.equalsIgnoreCase(existingPlanName) && existingPlan == planSelected
          && existingSubscriptionOptional.get().getPerson() == quantity.intValue()) {
        throw new PlanPersonException("Same Plan Cannot be Selected");
      }
      if (existingPlan == SubscriptionPlan.MONTHLY) {
        if (planSelected == SubscriptionPlan.MONTHLY) {

          if (optionalCustomerStripeDetails.isPresent()) {
            List<Subscription> subscriptions =
                Subscription.list(
                        Map.of("customer", optionalCustomerStripeDetails.get().getCustomerId()))
                    .getData();
            String subscriptionId="";
            for (Subscription sub : subscriptions) {
              if (!sub.getStatus()
                  .equals("canceled")) { // Ensure only active subscriptions are updated
                SubscriptionUpdateParams params =
                    SubscriptionUpdateParams.builder()
                        .addItem(
                            SubscriptionUpdateParams.Item.builder()
                                .setId(
                                    sub.getItems()
                                        .getData()
                                        .get(0)
                                        .getId()) // Get current subscription item ID
                                .setPrice(priceAmountTag)
                                .setQuantity(quantity) // Replace with your new Stripe price ID
                                .build())
                        .setProrationBehavior(
                            SubscriptionUpdateParams.ProrationBehavior
                                .NONE) // Optional: Handle proration
                        .build();

                Subscription updatedSubscription = sub.update(params);
                System.out.println("Updated subscription ID: " + updatedSubscription.getId());
                subscriptionId=updatedSubscription.getId();
              }
            }
            com.quantumai.customer.entity.Subscription newSubscription =
                new com.quantumai.customer.entity.Subscription();
            newSubscription.setSubscriptionPlan(planSelected);
            newSubscription.setAmount(amount);
            newSubscription.setStatus(SubscriptionEnum.UPCOMING);
            newSubscription.setSubscriptionDate(expiryDate);
            newSubscription.setExpiryDate(expiryDate.plusMonths(1));
            newSubscription.setCompanyId(companyId);
            newSubscription.setPerson(quantity.intValue());
            newSubscription.setStripeSubscriptionId(subscriptionId);
            newSubscription.setStripeCustomerId(optionalCustomerStripeDetails.get().getCustomerId());
            newSubscription.setSubscriptionName(currentPlanName);
            subscriptionRepository.save(newSubscription);
          }
        } else if (planSelected == SubscriptionPlan.ANNUAL) {
          if (optionalCustomerStripeDetails.isPresent()) {
            List<Subscription> subscriptions =
                    Subscription.list(
                                    Map.of("customer", optionalCustomerStripeDetails.get().getCustomerId()))
                            .getData();
            for (Subscription sub : subscriptions) {
              if (!sub.getStatus().equals("canceled")) {
                System.out.println("Canceling current subscription: " + sub.getId());
                sub.cancel(
                        Map.of("invoice_now", false, "prorate", false)); // Do not charge immediately
              }
            }

            Instant startDate =
                    expiryDate.atStartOfDay(ZoneId.of("UTC")).toInstant(); // Desired start date in UTC
            long trialEndTimestamp = startDate.getEpochSecond();

            String customerId = createCustomerIfNotExists(email, name);
            SubscriptionCreateParams params =
                    SubscriptionCreateParams.builder()
                            .setCustomer(customerId)
                            .addItem(
                                    SubscriptionCreateParams.Item.builder()
                                            .setPrice(priceAmountTag)
                                            .setQuantity(quantity)
                                            .build())
                            //
                            // .setBillingCycleAnchor(expiryDate.atStartOfDay(ZoneId.systemDefault()).toEpochSecond()) // ✅ Start from expiry date
                            .setPaymentBehavior(SubscriptionCreateParams.PaymentBehavior.DEFAULT_INCOMPLETE)
                            .setProrationBehavior(SubscriptionCreateParams.ProrationBehavior.NONE)
                            .addExpand("latest_invoice.payment_intent")
                            .setTrialEnd(trialEndTimestamp)
                            .build();
            Subscription subscription = Subscription.create(params);

            com.quantumai.customer.entity.Subscription newSubscription =
                    new com.quantumai.customer.entity.Subscription();
            newSubscription.setSubscriptionPlan(planSelected);
            newSubscription.setAmount(amount);
            newSubscription.setStatus(SubscriptionEnum.UPCOMING);
            newSubscription.setSubscriptionDate(expiryDate);
            newSubscription.setExpiryDate(expiryDate.plusYears(1));
            newSubscription.setCompanyId(companyId);
            newSubscription.setPerson(quantity.intValue());
            newSubscription.setStripeSubscriptionId(subscription.getId());
            newSubscription.setStripeCustomerId(optionalCustomerStripeDetails.get().getCustomerId());
            newSubscription.setSubscriptionName(currentPlanName);
            subscriptionRepository.save(newSubscription);
          }
        }

      } else {
        if (planSelected == SubscriptionPlan.ANNUAL) {

          if (optionalCustomerStripeDetails.isPresent()) {
            List<Subscription> subscriptions =
                Subscription.list(
                        Map.of("customer", optionalCustomerStripeDetails.get().getCustomerId()))
                    .getData();
            String subscriptionId="";
            for (Subscription sub : subscriptions) {
              if (!sub.getStatus()
                  .equals("canceled")) { // Ensure only active subscriptions are updated
                SubscriptionUpdateParams params =
                    SubscriptionUpdateParams.builder()
                        .addItem(
                            SubscriptionUpdateParams.Item.builder()
                                .setId(
                                    sub.getItems()
                                        .getData()
                                        .get(0)
                                        .getId()) // Get current subscription item ID
                                .setPrice(priceAmountTag)
                                .setQuantity(quantity) // Replace with your new Stripe price ID
                                .build())
                        .setProrationBehavior(
                            SubscriptionUpdateParams.ProrationBehavior
                                .NONE) // Optional: Handle proration
                        .build();

                Subscription updatedSubscription = sub.update(params);
                subscriptionId=updatedSubscription.getId();
                System.out.println("Updated subscription ID: " + updatedSubscription.getId());
              }
            }
            com.quantumai.customer.entity.Subscription newSubscription =
                new com.quantumai.customer.entity.Subscription();
            newSubscription.setSubscriptionPlan(planSelected);
            newSubscription.setAmount(amount);
            newSubscription.setStatus(SubscriptionEnum.UPCOMING);
            newSubscription.setSubscriptionDate(expiryDate);
            newSubscription.setExpiryDate(expiryDate.plusYears(1));
            newSubscription.setCompanyId(companyId);
            newSubscription.setPerson(quantity.intValue());
            newSubscription.setStripeSubscriptionId(subscriptionId);
            newSubscription.setStripeCustomerId(optionalCustomerStripeDetails.get().getCustomerId());
            newSubscription.setSubscriptionName(currentPlanName);
            subscriptionRepository.save(newSubscription);
          }
        } else if (planSelected == SubscriptionPlan.MONTHLY) {
          Instant startDate =
              expiryDate.atStartOfDay(ZoneId.of("UTC")).toInstant(); // Desired start date in UTC
          long trialEndTimestamp = startDate.getEpochSecond();

          String customerId = createCustomerIfNotExists(email, name);
          SubscriptionCreateParams params =
              SubscriptionCreateParams.builder()
                  .setCustomer(customerId)
                  .addItem(
                      SubscriptionCreateParams.Item.builder()
                          .setPrice(priceAmountTag)
                          .setQuantity(quantity)
                          .build())
                  //
                  // .setBillingCycleAnchor(expiryDate.atStartOfDay(ZoneId.systemDefault()).toEpochSecond()) // ✅ Start from expiry date
                  .setPaymentBehavior(SubscriptionCreateParams.PaymentBehavior.DEFAULT_INCOMPLETE)
                  .setProrationBehavior(SubscriptionCreateParams.ProrationBehavior.NONE)
                  .addExpand("latest_invoice.payment_intent")
                  .setTrialEnd(trialEndTimestamp)
                  .build();
          Subscription subscription = Subscription.create(params);

          com.quantumai.customer.entity.Subscription newSubscription =
              new com.quantumai.customer.entity.Subscription();
          newSubscription.setSubscriptionPlan(planSelected);
          newSubscription.setAmount(amount);
          newSubscription.setStatus(SubscriptionEnum.UPCOMING);
          newSubscription.setSubscriptionDate(expiryDate);
          newSubscription.setExpiryDate(expiryDate.plusMonths(1));
          newSubscription.setCompanyId(companyId);
          newSubscription.setPerson(quantity.intValue());
          newSubscription.setStripeSubscriptionId(subscription.getId());
          newSubscription.setStripeCustomerId(optionalCustomerStripeDetails.get().getCustomerId());
          newSubscription.setSubscriptionName(currentPlanName);
          subscriptionRepository.save(newSubscription);
        }
      }

      return null;
    }

    // If no existing subscription, create a new one immediately.
    // Save/attach the payment method before creating the subscription so Stripe
    // can use it for the first invoice and the local card record is ready.
    saveCard(paymentMethodId, email, cardHolderName, companyId);
    String customerId = createCustomerIfNotExists(email, name);

    SubscriptionCreateParams params =
        SubscriptionCreateParams.builder()
            .setCustomer(customerId)
            .addItem(
                SubscriptionCreateParams.Item.builder()
                    .setPrice(priceAmountTag)
                    .setQuantity(quantity)
                    .build())
            .setPaymentBehavior(SubscriptionCreateParams.PaymentBehavior.DEFAULT_INCOMPLETE)
            .addExpand("latest_invoice.payment_intent")
            .build();

    Subscription subscription = Subscription.create(params);
    Invoice latestInvoice = subscription.getLatestInvoiceObject();
    PaymentIntent invoicePaymentIntent =
        latestInvoice == null ? null : latestInvoice.getPaymentIntentObject();

    if (invoicePaymentIntent == null) {
      throw new Exception(
          "Stripe did not create a payment intent for the first subscription invoice. "
              + "Subscription ID: " + subscription.getId());
    }

    String paymentIntentId = invoicePaymentIntent.getId();

    // Persist both records BEFORE confirming the PaymentIntent. Stripe can send
    // payment_intent.succeeded immediately; saving first prevents a webhook race
    // in which the event arrives before the Payment document exists.
    Payment payment = new Payment();
    payment.setPaymentStatus(PaymentStatus.PENDING);
    Long invoiceSeq = invoiceService.getNextInvoiceSequence();
    payment.setPaymentId("INV-" + invoiceSeq);
    payment.setPaymentType(PaymentType.CREDIT_CARD);
    payment.setDescription("Subscription Payment");
    payment.setCompanyId(companyId);
    payment.setAmount(amount);
    payment.setCurrency(selectedStripePrice.getCurrency());
    payment.setStartDate(LocalDateTime.now());
    payment.setEndDate(
        planSelected == SubscriptionPlan.MONTHLY
            ? LocalDateTime.now().plusMonths(1)
            : LocalDateTime.now().plusYears(1).minusDays(1));
    payment.setPerson(quantity.intValue());
    payment.setTransactionDate(LocalDateTime.now());
    payment.setPlanSelected(planSelected);
    payment.setPaymentIntentId(paymentIntentId);
    payment.setStripeSubscriptionId(subscription.getId());
    if (subscription.getLatestInvoice() != null) {
      payment.setInvoiceId(subscription.getLatestInvoice());
    }
    paymentRepository.save(payment);

    com.quantumai.customer.entity.Subscription newSubscription =
        new com.quantumai.customer.entity.Subscription();
    newSubscription.setSubscriptionPlan(planSelected);
    newSubscription.setAmount(amount);
    newSubscription.setStatus(SubscriptionEnum.PENDING);
    newSubscription.setSubscriptionDate(LocalDate.now());
    newSubscription.setExpiryDate(
        planSelected == SubscriptionPlan.MONTHLY
            ? LocalDate.now().plusMonths(1)
            : LocalDate.now().plusYears(1));
    newSubscription.setCompanyId(companyId);
    newSubscription.setPerson(quantity.intValue());
    newSubscription.setStripeSubscriptionId(subscription.getId());
    newSubscription.setStripeCustomerId(customerId);
    newSubscription.setSubscriptionName(currentPlanName);
    subscriptionRepository.save(newSubscription);

    // Confirm only after MongoDB has the pending records. If confirmation
    // requires customer action or fails, the pending records remain available
    // for the appropriate Stripe webhook / retry flow.
    PaymentIntent confirmedIntent;
    try {
      confirmedIntent = PaymentIntent.retrieve(paymentIntentId).confirm();
    } catch (StripeException confirmationError) {
      PaymentIntent latest = PaymentIntent.retrieve(paymentIntentId);
      if ("requires_action".equalsIgnoreCase(latest.getStatus())) {
        throw new PaymentActionRequiredException(
            "Customer authentication is required to activate this subscription.",
            latest.getClientSecret(),
            latest.getId());
      }
      throw confirmationError;
    }
    if ("requires_action".equalsIgnoreCase(confirmedIntent.getStatus())) {
      throw new PaymentActionRequiredException(
          "Customer authentication is required to activate this subscription.",
          confirmedIntent.getClientSecret(),
          confirmedIntent.getId());
    }
    if ("succeeded".equalsIgnoreCase(confirmedIntent.getStatus())) {
      payment.setPaymentStatus(PaymentStatus.PAID);
      if (confirmedIntent.getLatestChargeObject() != null) {
        payment.setChargeId(confirmedIntent.getLatestChargeObject().getId());
      }
      paymentRepository.save(payment);
      newSubscription.setStatus(SubscriptionEnum.ACTIVE);
      subscriptionRepository.save(newSubscription);
    } else {
      System.out.println(
          "Subscription payment remains pending. PaymentIntent="
              + paymentIntentId
              + ", status="
              + confirmedIntent.getStatus());
    }

    return subscription;
  }

  public void saveCard(
      String paymentMethodId, String customerEmail, String cardholderName, Long companyId)
      throws Exception {
    Stripe.apiKey = secretKey;

    // ✅ STEP 1: Check if a card already exists for this company
    Optional<CustomerStripeDetails> existingCardOptional =
        customerStripeDetailsRepository.findByCompanyId(companyId);

    if (existingCardOptional.isPresent()) {
      // ✅ Card already exists, check subscription status
      Optional<com.quantumai.customer.entity.Subscription> subscriptionOptional =
          subscriptionRepository.findByCompanyIdAndStatus(companyId, SubscriptionEnum.ACTIVE);

//      if (subscriptionOptional.isPresent()) {
//        // ✅ Active subscription exists - don't allow card change
//        throw new Exception("❌ Cannot change card while subscription is ACTIVE. Please cancel the subscription first.");
//      }

      // ✅ Check if subscription is PENDING
      Optional<com.quantumai.customer.entity.Subscription> pendingSubscriptionOptional =
          subscriptionRepository.findByCompanyIdAndStatus(companyId, SubscriptionEnum.PENDING);

      if (pendingSubscriptionOptional.isPresent()) {
        // ✅ Pending subscription exists - don't allow card change
        throw new Exception("❌ Cannot change card while subscription is PENDING. Please wait for the subscription to be processed.");
      }

      // ✅ Only allow card change if subscription is FAILED
      Optional<com.quantumai.customer.entity.Subscription> failedSubscriptionOptional =
          subscriptionRepository.findByCompanyIdAndStatus(companyId, SubscriptionEnum.FAILED);

//      if (failedSubscriptionOptional.isEmpty()) {
//        // ✅ No failed subscription - don't allow card change unless there's no subscription at all
//        List<com.quantumai.customer.entity.Subscription> allSubscriptions =
//            subscriptionRepository.findByCompanyId(companyId);
//        if (!allSubscriptions.isEmpty()) {
//          throw new Exception("Card can only be changed when subscription is FAILED. Current status: " + allSubscriptions.get(0).getStatus());
//        }
//      }

      // ✅ Remove old card before saving new one
      stripeService.removeCard(existingCardOptional.get().getPaymentMethodId());
    }

    // ✅ STEP 2: Save the new card
    Customer customer =
        stripeService.findCustomerByEmail(customerEmail); // ✅ Check for existing customer
    String myCustomerId = null;
    if (customer == null) {
      // ✅ If no customer exists, create a new one
      Map<String, Object> customerParams = new HashMap<>();
      customerParams.put("email", customerEmail);
      customerParams.put("name", cardholderName);
      customer = Customer.create(customerParams);
    } else {
      // ✅ If customer exists, update name (optional)
      Optional<CustomerStripeDetails> optionalcustomerStripeDetails =
          customerStripeDetailsRepository.findByCompanyId(companyId);
      if (optionalcustomerStripeDetails.isPresent()) {
        myCustomerId = optionalcustomerStripeDetails.get().getId();
      }
      Map<String, Object> updateParams = new HashMap<>();
      updateParams.put("name", cardholderName); // Update name if changed
      customer.update(updateParams);
    }

    // ✅ Attach the new Payment Method to the existing/new Customer
    PaymentMethod paymentMethod = PaymentMethod.retrieve(paymentMethodId);
    String attachedCustomerId = paymentMethod.getCustomer();
    if (attachedCustomerId == null) {
      paymentMethod.attach(Map.of("customer", customer.getId()));
    } else if (!customer.getId().equals(attachedCustomerId)) {
      throw new Exception("The selected payment method belongs to a different Stripe customer.");
    }

    CustomerUpdateParams customerUpdateParams =
        CustomerUpdateParams.builder()
            .setInvoiceSettings(
                CustomerUpdateParams.InvoiceSettings.builder()
                    .setDefaultPaymentMethod(paymentMethodId)
                    .build())
            .build();
    customer.update(customerUpdateParams);

    // ✅ Update PaymentMethod with latest Cardholder Name
    Map<String, Object> billingDetails = new HashMap<>();
    billingDetails.put("name", cardholderName); // ✅ Add cardholder name
    Map<String, Object> updatePaymentParams = new HashMap<>();
    updatePaymentParams.put("billing_details", billingDetails);
    paymentMethod.update(updatePaymentParams);

    // ✅ Store in MongoDB (Only one card per company)
    CustomerStripeDetails customerStripeDetails = new CustomerStripeDetails();
    customerStripeDetails.setId(myCustomerId);
    customerStripeDetails.setCompanyId(companyId);
    customerStripeDetails.setCustomerId(customer.getId());
    customerStripeDetails.setPaymentMethodId(paymentMethod.getId());
    customerStripeDetails.setFirstName(cardholderName);
    customerStripeDetails.setEmail(customerEmail);
    customerStripeDetailsRepository.save(customerStripeDetails);

    System.out.println("✅ Card saved successfully for customer ID: " + customer.getId());
  }

  private Invoice createInvoice(String customerId, Long amount, String currency, String description)
      throws StripeException {
    // 1️⃣ Create Invoice Item (Adding the amount to the invoice)
    InvoiceItemCreateParams invoiceItemParams =
        InvoiceItemCreateParams.builder()
            .setCustomer(customerId)
            .setAmount(amount * 100) // Convert to cents
            .setCurrency(currency)
            .setDescription(description)
            .build();
    InvoiceItem.create(invoiceItemParams);

    // 2️⃣ Create the Invoice
    InvoiceCreateParams invoiceParams =
        InvoiceCreateParams.builder()
            .setCustomer(customerId)
            .setAutoAdvance(true) // Automatically finalize invoice
            .build();
    Invoice invoice = Invoice.create(invoiceParams);

    // 3️⃣ Finalize the Invoice (Required to generate invoice PDF)
    return invoice.finalizeInvoice();
  }

  public String createCustomerIfNotExists(String email, String name) throws StripeException {
    String startingAfter = null;

    while (true) { // ✅ Loop through all customers using pagination
      CustomerListParams.Builder paramsBuilder = CustomerListParams.builder().setLimit(100L);
      if (startingAfter != null) {
        paramsBuilder.setStartingAfter(startingAfter);
      }

      List<Customer> customers = Customer.list(paramsBuilder.build()).getData();

      for (Customer customer : customers) {
        if (customer.getEmail().equalsIgnoreCase(email)) {
          return customer.getId(); // ✅ Found the customer, return it
        }
      }

      if (customers.size() < 100) {
        break; // ✅ No more customers left, stop the loop
      }

      startingAfter = customers.get(customers.size() - 1).getId(); // ✅ Move to the next page
    }

    // ❌ No customer found
    CustomerCreateParams customerParams =
        CustomerCreateParams.builder().setEmail(email).setName(name).build();
    Customer customer = Customer.create(customerParams);

    return customer.getId();
  }

  public void cancelUpcomingSubscriptionStripe(Long companyId, String companyName, String email)
      throws Exception {
    List<com.quantumai.customer.entity.Subscription> subscriptionList =
        subscriptionRepository.findByCompanyId(companyId);
    Optional<com.quantumai.customer.entity.Subscription> upcomingPlan =
        subscriptionRepository.findByCompanyIdAndStatus(companyId, SubscriptionEnum.UPCOMING);

    String priceAmountTag;
    if (upcomingPlan.isPresent()) {

      Optional<CustomerStripeDetails> optionalCustomerStripeDetails =
          customerStripeDetailsRepository.findByCompanyId(companyId);
      if (optionalCustomerStripeDetails.isPresent()) {
        List<Subscription> subscriptions =
            Subscription.list(
                    Map.of("customer", optionalCustomerStripeDetails.get().getCustomerId()))
                .getData();
        for (Subscription sub : subscriptions) {
          if (!sub.getStatus()
              .equals("canceled")) { // Ensure only active subscriptions are canceled
            sub.cancel(
                Map.of(
                    "invoice_now", false,
                    "prorate", false));
          }
        }

        // Delete Upcoming from database
        subscriptionRepository.delete(upcomingPlan.get());
        Optional<com.quantumai.customer.entity.Subscription> currentPlan =
            subscriptionRepository.findByCompanyIdAndStatus(companyId, SubscriptionEnum.ACTIVE);
        if (currentPlan.isEmpty()) {
          throw new Exception("No Active Subscription");
        }
        String currentPlanName = currentPlan.get().getSubscriptionName();
        if ("Scale".equalsIgnoreCase(currentPlanName)) {
          if (currentPlan.get().getSubscriptionPlan() == SubscriptionPlan.MONTHLY) {
            priceAmountTag = scaleMonthlyPriceId; // Monthly plan price ID
          } else {
            priceAmountTag = scaleYearlyPriceId; // Annual plan price ID
          }
        }
        else {
          if (currentPlan.get().getSubscriptionPlan() == SubscriptionPlan.MONTHLY) {
            priceAmountTag =growthMonthlyPriceId; // Monthly plan price ID
          } else {
            priceAmountTag = growthYearlyPriceId; // Annual plan price ID
          }
        }

        // Re Subscribe current Subscription
        Instant startDate =
            currentPlan
                .get()
                .getExpiryDate()
                .atStartOfDay(ZoneId.of("UTC"))
                .toInstant(); // Desired start date in UTC
        long trialEndTimestamp = startDate.getEpochSecond();
        String customerId = createCustomerIfNotExists(email, companyName);
        SubscriptionCreateParams params =
            SubscriptionCreateParams.builder()
                .setCustomer(customerId)
                .addItem(
                    SubscriptionCreateParams.Item.builder()
                        .setPrice(priceAmountTag)
                        .setQuantity(currentPlan.get().getPerson().longValue())
                        .build())
                //
                // .setBillingCycleAnchor(expiryDate.atStartOfDay(ZoneId.systemDefault()).toEpochSecond()) // ✅ Start from expiry date
                .setPaymentBehavior(SubscriptionCreateParams.PaymentBehavior.DEFAULT_INCOMPLETE)
                .setProrationBehavior(SubscriptionCreateParams.ProrationBehavior.NONE)
                .addExpand("latest_invoice.payment_intent")
                .setTrialEnd(trialEndTimestamp)
                .build();
        Subscription subscription = Subscription.create(params);
      }
    }
  }

  // ADD these two constants next to GROWTH_MONTHLY / SCALE_MONTHLY:
  // private static final BigDecimal GROWTH_YEARLY = new BigDecimal("216");
  // private static final BigDecimal SCALE_YEARLY  = new BigDecimal("270");

  // Replace ONLY this method in PaymentService. No new imports are needed
  // (BigDecimal, RoundingMode, GROWTH_MONTHLY and SCALE_MONTHLY already exist in your class).
  // The class is already @Transactional, so the DB writes commit or roll back together.
  public void startUpcomingSubscriptionStripe(Long companyId, String companyName, String email)
      throws PlanDowngradeException, Exception {
    Optional<com.quantumai.customer.entity.Subscription> upcomingOptional =
        subscriptionRepository.findByCompanyIdAndStatus(companyId, SubscriptionEnum.UPCOMING);
    Optional<com.quantumai.customer.entity.Subscription> currentOptional =
        subscriptionRepository.findByCompanyIdAndStatus(companyId, SubscriptionEnum.ACTIVE);

    if (upcomingOptional.isEmpty()) {
      throw new Exception("No upcoming subscription change was found.");
    }
    if (currentOptional.isEmpty()) {
      throw new Exception("No active subscription was found.");
    }

    com.quantumai.customer.entity.Subscription upcoming = upcomingOptional.get();
    com.quantumai.customer.entity.Subscription current = currentOptional.get();

    List<Payment> pendingChangePayments =
        paymentRepository.findByCompanyIdAndPaymentStatusOrderByTransactionDateDesc(
            companyId, PaymentStatus.PENDING);
    boolean changePaymentPending =
        pendingChangePayments.stream()
            .anyMatch(payment -> upcoming.getId().equals(payment.getTargetSubscriptionId()));
    if (changePaymentPending) {
      throw new Exception(
          "A payment for this subscription change is already pending. "
              + "Wait for Stripe confirmation before retrying.");
    }

    if (current.getSubscriptionPlan() != upcoming.getSubscriptionPlan()) {
      throw new PlanDowngradeException(
          "Changing monthly/annual billing frequency immediately is not supported. "
              + "The change will take effect at the next renewal.");
    }

    String currentName =
        current.getSubscriptionName() == null ? "Growth" : current.getSubscriptionName().trim();
    String targetName =
        upcoming.getSubscriptionName() == null ? currentName : upcoming.getSubscriptionName().trim();
    boolean planUpgrade = "Growth".equalsIgnoreCase(currentName) && "Scale".equalsIgnoreCase(targetName);
    boolean planDowngrade = "Scale".equalsIgnoreCase(currentName) && "Growth".equalsIgnoreCase(targetName);
    boolean samePlan = currentName.equalsIgnoreCase(targetName);

    int currentUsers = current.getPerson() == null ? 0 : current.getPerson();
    int requestedUsers = upcoming.getPerson() == null ? 0 : upcoming.getPerson();
    if (currentUsers <= 0 || requestedUsers <= 0) {
      throw new Exception("Subscription user quantity must be greater than zero.");
    }

    // Reductions are applied only at renewal. The exception is a Scale -> Growth
    // downgrade combined with an immediate increase in users.
    if (requestedUsers < currentUsers && !planUpgrade) {
      throw new PlanDowngradeException(
          "User reductions take effect at the next renewal and cannot be started immediately.");
    }
    if (planDowngrade && requestedUsers <= currentUsers) {
      throw new PlanDowngradeException(
          "A Scale-to-Growth downgrade cannot start immediately. It remains scheduled for renewal.");
    }
    if (!planUpgrade && !planDowngrade && !samePlan) {
      throw new Exception("Unsupported subscription plan transition.");
    }
    if (samePlan && requestedUsers <= currentUsers) {
      throw new PlanDowngradeException(
          "There is no immediate increase to apply. The requested change remains scheduled for renewal.");
    }

    if (current.getSubscriptionPlan() == SubscriptionPlan.ANNUAL
        && current.getExpiryDate() == null) {
      throw new Exception("Current annual subscription expiry date is missing.");
    }

    Price currentStripePrice =
        Price.retrieve(resolveStripePriceId(currentName, current.getSubscriptionPlan()));
    Price targetStripePrice =
        Price.retrieve(resolveStripePriceId(targetName, upcoming.getSubscriptionPlan()));
    if (currentStripePrice.getUnitAmount() == null || targetStripePrice.getUnitAmount() == null) {
      throw new Exception("Growth and Scale Stripe Prices must use fixed per-user unit amounts.");
    }
    if (!currentStripePrice.getCurrency().equalsIgnoreCase(targetStripePrice.getCurrency())) {
      throw new Exception("Current and selected subscription prices must use the same currency.");
    }

    double currentRatePerUser = currentStripePrice.getUnitAmount() / 100d;
    double targetRatePerUser = targetStripePrice.getUnitAmount() / 100d;

    // Normalize legacy/local amounts against Stripe's actual recurring Price.
    current.setAmount(currentRatePerUser * currentUsers);
    upcoming.setAmount(targetRatePerUser * requestedUsers);
    subscriptionRepository.save(current);
    subscriptionRepository.save(upcoming);

    int addedUsers = Math.max(0, requestedUsers - currentUsers);

    double chargeBeforeProration;
    if (planUpgrade) {
      // Growth -> Scale: re-rate all current users, then charge added users at Scale.
      // If fewer users are requested, retain current seats until renewal.
      chargeBeforeProration =
          currentUsers * Math.max(0d, targetRatePerUser - currentRatePerUser)
              + addedUsers * targetRatePerUser;
    } else if (planDowngrade) {
      // Scale -> Growth with more users: keep Scale for the remaining term and
      // charge only added users at the current Scale rate.
      chargeBeforeProration = addedUsers * currentRatePerUser;
    } else {
      // Same plan, more users: charge only the additional seats.
      chargeBeforeProration = addedUsers * targetRatePerUser;
    }

    double prorationFactor = 1d;
    if (current.getSubscriptionPlan() == SubscriptionPlan.ANNUAL) {
      long monthsLeft =
          Math.max(
              0L,
              ChronoUnit.MONTHS.between(
                  LocalDate.now().withDayOfMonth(1),
                  current.getExpiryDate().withDayOfMonth(1)));
      prorationFactor = monthsLeft / 12d;
    }
    long chargeCents = Math.round(chargeBeforeProration * prorationFactor * 100d);

    if (chargeCents > 0) {
      Optional<CustomerStripeDetails> stripeDetails =
          customerStripeDetailsRepository.findByCompanyId(companyId);
      if (stripeDetails.isEmpty()
          || stripeDetails.get().getCustomerId() == null
          || stripeDetails.get().getPaymentMethodId() == null) {
        throw new Exception("Saved Stripe customer or payment method is missing.");
      }

      PaymentIntentCreateParams createParams =
          PaymentIntentCreateParams.builder()
              .setCustomer(stripeDetails.get().getCustomerId())
              .setAmount(chargeCents)
              .setCurrency(targetStripePrice.getCurrency())
              .setPaymentMethod(stripeDetails.get().getPaymentMethodId())
              .build();

      // Create first, persist the PaymentIntent ID, and only then confirm it.
      // This ensures the success webhook can always find the Payment record.
      PaymentIntent paymentIntent = PaymentIntent.create(createParams);
      Payment payment = new Payment();
      payment.setPaymentStatus(PaymentStatus.PENDING);
      payment.setPaymentId("INV-" + invoiceService.getNextInvoiceSequence());
      payment.setPaymentType(PaymentType.CREDIT_CARD);
      payment.setDescription("Immediate subscription change");
      payment.setCompanyId(companyId);
      payment.setAmount(chargeCents / 100d);
      payment.setCurrency("usd");
      payment.setPerson(requestedUsers);
      payment.setPlanSelected(current.getSubscriptionPlan());
      payment.setTransactionDate(LocalDateTime.now());
      payment.setPaymentIntentId(paymentIntent.getId());
      payment.setStripeSubscriptionId(current.getStripeSubscriptionId());
      payment.setTargetSubscriptionId(upcoming.getId());
      payment.setSubscriptionChangeApplied(false);
      applyPaymentBillingPeriod(payment, current);
      paymentRepository.save(payment);

      PaymentIntent confirmed;
      try {
        confirmed =
            PaymentIntent.retrieve(paymentIntent.getId())
                .confirm(
                    com.stripe.param.PaymentIntentConfirmParams.builder()
                        .setOffSession(true)
                        .build());
      } catch (StripeException confirmationError) {
        PaymentIntent latest = PaymentIntent.retrieve(paymentIntent.getId());
        if ("requires_action".equalsIgnoreCase(latest.getStatus())) {
          throw new PaymentActionRequiredException(
              "Customer authentication is required to complete this subscription change.",
              latest.getClientSecret(),
              latest.getId());
        }
        throw confirmationError;
      }

      if ("requires_action".equalsIgnoreCase(confirmed.getStatus())) {
        throw new PaymentActionRequiredException(
            "Customer authentication is required to complete this subscription change.",
            confirmed.getClientSecret(),
            confirmed.getId());
      }
      if (!"succeeded".equalsIgnoreCase(confirmed.getStatus())) {
        throw new Exception(
            "Payment has not completed. Stripe status: "
                + confirmed.getStatus()
                + ". PaymentIntent: "
                + confirmed.getId());
      }

      payment.setPaymentStatus(PaymentStatus.PAID);
      if (confirmed.getLatestChargeObject() != null) {
        payment.setChargeId(confirmed.getLatestChargeObject().getId());
      }
      paymentRepository.save(payment);
      completeImmediateSubscriptionChange(payment);
    } else {
      completeImmediateSubscriptionChangeWithoutPayment(companyId, upcoming.getId());
    }
  }

  /**
   * Applies an immediate change only after its PaymentIntent has succeeded.
   * Safe to call from both the synchronous confirmation path and the webhook.
   */
  public void completeImmediateSubscriptionChange(Payment payment) {
    if (payment == null || payment.getTargetSubscriptionId() == null) {
      return;
    }
    Payment storedPayment =
        payment.getId() == null
            ? payment
            : paymentRepository.findById(payment.getId()).orElse(payment);
    if (Boolean.TRUE.equals(storedPayment.getSubscriptionChangeApplied())) {
      return;
    }
    if (storedPayment.getPaymentStatus() != PaymentStatus.PAID) {
      return;
    }
    completeImmediateSubscriptionChangeWithoutPayment(
        storedPayment.getCompanyId(), storedPayment.getTargetSubscriptionId());
    storedPayment.setSubscriptionChangeApplied(true);
    paymentRepository.save(storedPayment);
  }

  private void completeImmediateSubscriptionChangeWithoutPayment(
      Long companyId, String upcomingId) {
    Optional<com.quantumai.customer.entity.Subscription> upcomingOptional =
        subscriptionRepository.findById(upcomingId);
    Optional<com.quantumai.customer.entity.Subscription> currentOptional =
        subscriptionRepository.findByCompanyIdAndStatus(companyId, SubscriptionEnum.ACTIVE);
    if (upcomingOptional.isEmpty() || currentOptional.isEmpty()) {
      return;
    }

    com.quantumai.customer.entity.Subscription upcoming = upcomingOptional.get();
    com.quantumai.customer.entity.Subscription current = currentOptional.get();
    String currentName =
        current.getSubscriptionName() == null ? "Growth" : current.getSubscriptionName().trim();
    String targetName =
        upcoming.getSubscriptionName() == null ? currentName : upcoming.getSubscriptionName().trim();
    int currentUsers = current.getPerson() == null ? 0 : current.getPerson();
    int requestedUsers = upcoming.getPerson() == null ? currentUsers : upcoming.getPerson();
    double currentRatePerUser =
        current.getAmount() == null || currentUsers == 0
            ? 0d
            : current.getAmount() / currentUsers;
    double targetRatePerUser =
        upcoming.getAmount() == null || requestedUsers == 0
            ? 0d
            : upcoming.getAmount() / requestedUsers;

    boolean planUpgrade =
        "Growth".equalsIgnoreCase(currentName) && "Scale".equalsIgnoreCase(targetName);
    boolean planDowngrade =
        "Scale".equalsIgnoreCase(currentName) && "Growth".equalsIgnoreCase(targetName);

    if (planUpgrade) {
      int effectiveUsersNow = Math.max(currentUsers, requestedUsers);
      if (requestedUsers < currentUsers) {
        effectiveUsersNow = currentUsers;
      }
      current.setSubscriptionName(targetName);
      current.setAmount(targetRatePerUser * effectiveUsersNow);
      current.setPerson(effectiveUsersNow);
      current.setSubscriptionPlan(upcoming.getSubscriptionPlan());
      subscriptionRepository.save(current);

      if (requestedUsers >= currentUsers) {
        subscriptionRepository.delete(upcoming);
      }
      // Fewer seats requested: keep UPCOMING to reduce seats at renewal.
      return;
    }

    if (planDowngrade) {
      if (requestedUsers > currentUsers) {
        // Keep Scale until renewal, but add the extra seats immediately.
        current.setPerson(requestedUsers);
        current.setAmount(currentRatePerUser * requestedUsers);
        subscriptionRepository.save(current);
      }
      // Keep Growth UPCOMING for the next renewal.
      return;
    }

    if (requestedUsers > currentUsers) {
      current.setPerson(requestedUsers);
      current.setAmount(targetRatePerUser * requestedUsers);
      subscriptionRepository.save(current);
      subscriptionRepository.delete(upcoming);
    }
  }

  private String resolveStripePriceId(String subscriptionName, SubscriptionPlan plan) {
    boolean scale = "Scale".equalsIgnoreCase(subscriptionName);
    if (scale) {
      return plan == SubscriptionPlan.MONTHLY ? scaleMonthlyPriceId : scaleYearlyPriceId;
    }
    return plan == SubscriptionPlan.MONTHLY ? growthMonthlyPriceId : growthYearlyPriceId;
  }
//  public void startUpcomingSubscriptionStripe(Long companyId, String companyName, String email)
//          throws PlanDowngradeException, Exception {
//    List<com.quantumai.customer.entity.Subscription> subscriptionList =
//            subscriptionRepository.findByCompanyId(companyId);
//    Optional<com.quantumai.customer.entity.Subscription> optionalUpcomingPlan =
//            subscriptionRepository.findByCompanyIdAndStatus(companyId, SubscriptionEnum.UPCOMING);
//    Optional<com.quantumai.customer.entity.Subscription> optionalCurrentPlan =
//            subscriptionRepository.findByCompanyIdAndStatus(companyId, SubscriptionEnum.ACTIVE);
//
//    if (optionalUpcomingPlan.isPresent()) {
//
//      Optional<CustomerStripeDetails> optionalCustomerStripeDetails =
//              customerStripeDetailsRepository.findByCompanyId(companyId);
//      if (optionalCustomerStripeDetails.isPresent()) {
//
//        if (optionalCurrentPlan.isPresent()) {
//          com.quantumai.customer.entity.Subscription currentSubscription =
//                  optionalCurrentPlan.get();
//          com.quantumai.customer.entity.Subscription upcomingSubscription =
//                  optionalUpcomingPlan.get();
//          System.out.println(
//                  "=======> Current Person "
//                          + currentSubscription.getPerson()
//                          + " Upcoming Person "
//                          + upcomingSubscription.getPerson());
//          if (currentSubscription.getSubscriptionPlan() == SubscriptionPlan.MONTHLY
//                  && upcomingSubscription.getSubscriptionPlan() == SubscriptionPlan.MONTHLY
//                  && upcomingSubscription.getPerson() >= currentSubscription.getPerson()) {
//
//            String stripeCustomerId = optionalCustomerStripeDetails.get().getCustomerId();
//            String paymentMethodId = optionalCustomerStripeDetails.get().getPaymentMethodId();
//            BigDecimal totalAmount; // dollars, kept as BigDecimal so cents are never truncated
//            if (currentSubscription.getSubscriptionName().equals("Growth")
//                    && upcomingSubscription.getSubscriptionName().equals("Scale")) {
//              int currentSeats = currentSubscription.getPerson();
//              int upcomingSeats = upcomingSubscription.getPerson();
//
//              // Existing seats pay the price difference for the plan upgrade
//              BigDecimal upgradeCost =
//                      SCALE_MONTHLY.subtract(GROWTH_MONTHLY).multiply(BigDecimal.valueOf(currentSeats));
//
//              // Newly added seats pay the full new plan price
//              int addedSeats = Math.max(0, upcomingSeats - currentSeats);
//              BigDecimal newSeatsCost = SCALE_MONTHLY.multiply(BigDecimal.valueOf(addedSeats));
//
//              totalAmount = upgradeCost.add(newSeatsCost);
//
//            } else if ((currentSubscription.getSubscriptionName().equals("Scale")
//                    && upcomingSubscription.getSubscriptionName().equals("Scale")
//                    && (upcomingSubscription.getPerson().equals(currentSubscription.getPerson())))
//                    || (currentSubscription.getSubscriptionName().equals("Growth")
//                    && upcomingSubscription.getSubscriptionName().equals("Growth")
//                    && (upcomingSubscription.getPerson().equals(currentSubscription.getPerson())))
//                    || (currentSubscription.getSubscriptionName().equals("Scale")
//                    && upcomingSubscription.getSubscriptionName().equals("Growth"))) {
//              throw new PlanDowngradeException("Cannot Process Request");
//
//            } else {
//              // Same plan, more seats: new seats pay the per-seat price (no truncation)
//              BigDecimal amountPerPerson =
//                      BigDecimal.valueOf(upcomingSubscription.getAmount())
//                              .divide(
//                                      BigDecimal.valueOf(upcomingSubscription.getPerson()),
//                                      2,
//                                      RoundingMode.HALF_UP);
//              totalAmount =
//                      amountPerPerson.multiply(
//                              BigDecimal.valueOf(
//                                      upcomingSubscription.getPerson() - currentSubscription.getPerson()));
//            }
//
//            // Single source of truth for the charge amount
//            long amountInCents =
//                    totalAmount.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact();
//            log.info("Monthly upgrade: total=${}, cents={}", totalAmount, amountInCents);
//
//            if (amountInCents > 0 && amountInCents < 50) {
//              throw new Exception(
//                      "Charge of " + amountInCents + " cents is below Stripe's minimum of 50 cents");
//            }
//
//            if (stripeCustomerId != null && paymentMethodId != null) {
//
//              // Only charge when there is something to charge; a $0 change still activates the plan
//              if (amountInCents >= 50) {
//                PaymentIntentCreateParams params =
//                        PaymentIntentCreateParams.builder()
//                                .setCustomer(stripeCustomerId) // Set customer ID
//                                .setAmount(amountInCents) // already in cents
//                                .setCurrency("usd") // Change as per your currency
//                                .setPaymentMethod(paymentMethodId) // Use the saved card
//                                .setConfirm(true) // Confirm payment immediately
//                                .setOffSession(
//                                        true) // Use for subscriptions to charge without user interaction
//                                .build();
//                log.info("PaymentIntentCreateParams: " + params.toString());
//                PaymentIntent paymentIntent = PaymentIntent.create(params);
//                // Off-session confirm has no subscription invoice, so invoice.payment_succeeded
//                // never fires. Apply the result here; the webhook often arrives before commit.
//                if (!"succeeded".equals(paymentIntent.getStatus())) {
//                  throw new Exception(
//                          "Payment was not completed. Status: " + paymentIntent.getStatus());
//                }
//                System.out.println(
//                        "Payment successful. PaymentIntent ID: " + paymentIntent.getId());
//
//                Payment payment = new Payment();
//                payment.setPaymentStatus(PaymentStatus.PAID);
//                Long invoiceSeq = invoiceService.getNextInvoiceSequence();
//                payment.setPaymentId("INV-" + invoiceSeq);
//                payment.setPaymentType(PaymentType.CREDIT_CARD);
//                payment.setDescription("Subscription Payment");
//                payment.setCompanyId(companyId);
//                payment.setAmount(totalAmount.doubleValue());
//                payment.setPlanSelected(SubscriptionPlan.MONTHLY);
//                payment.setPerson(
//                        upcomingSubscription.getPerson() - currentSubscription.getPerson());
//                payment.setTransactionDate(LocalDateTime.now());
//                applyPaymentBillingPeriod(payment, currentSubscription);
//
//                payment.setPaymentIntentId(paymentIntent.getId());
//                if (paymentIntent.getLatestCharge() != null) {
//                  payment.setChargeId(paymentIntent.getLatestCharge()); // charge ID string
//                }
//
//                payment.setInvoiceId(paymentIntent.getInvoice());
//                paymentRepository.save(payment);
//              } else {
//                log.info("No charge required for companyId={}; activating upcoming plan", companyId);
//              }
//
//              upcomingSubscription.setStatus(SubscriptionEnum.ACTIVE);
//              alignToCurrentBillingPeriod(upcomingSubscription, currentSubscription);
//              preserveUpcomingPlanName(upcomingSubscription, currentSubscription);
//              subscriptionRepository.save(upcomingSubscription);
//              subscriptionRepository.delete(currentSubscription);
//            } else {
//              throw new Exception("Stripe Customer ID or Payment Method ID is missing");
//            }
//          } else if (currentSubscription.getSubscriptionPlan() == SubscriptionPlan.ANNUAL
//                  && upcomingSubscription.getSubscriptionPlan() == SubscriptionPlan.ANNUAL
//                  && upcomingSubscription.getPerson() > currentSubscription.getPerson()) {
//
//            String stripeCustomerId = optionalCustomerStripeDetails.get().getCustomerId();
//
//            // Get the saved payment method ID
//            String paymentMethodId = optionalCustomerStripeDetails.get().getPaymentMethodId();
//            long leftMonths =
//                    ChronoUnit.MONTHS.between(
//                            LocalDate.now().withDayOfMonth(1),
//                            currentSubscription.getExpiryDate().withDayOfMonth(1));
//            if (leftMonths < 0) {
//              leftMonths = 0;
//            }
//            int increasedPerson =
//                    upcomingSubscription.getPerson() - currentSubscription.getPerson();
//
//            // per-seat price for the remaining months, rounded to cents (no integer division)
//            BigDecimal amountPerPerson =
//                    BigDecimal.valueOf(upcomingSubscription.getAmount())
//                            .multiply(BigDecimal.valueOf(leftMonths))
//                            .divide(
//                                    BigDecimal.valueOf(12L * upcomingSubscription.getPerson()),
//                                    2,
//                                    RoundingMode.HALF_UP);
//            BigDecimal totalAmount = amountPerPerson.multiply(BigDecimal.valueOf(increasedPerson));
//            long amountInCents =
//                    totalAmount.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact();
//
//            System.out.println(
//                    "leftMonths-->"
//                            + leftMonths
//                            + " Amount---------->"
//                            + totalAmount
//                            + " increasedPerson--->"
//                            + increasedPerson);
//
//            if (amountInCents > 0 && amountInCents < 50) {
//              throw new Exception(
//                      "Charge of " + amountInCents + " cents is below Stripe's minimum of 50 cents");
//            }
//
//            if (stripeCustomerId != null && paymentMethodId != null) {
//
//              // leftMonths == 0 gives a $0 charge: skip Stripe and just activate the plan
//              if (amountInCents >= 50) {
//                PaymentIntentCreateParams params =
//                        PaymentIntentCreateParams.builder()
//                                .setCustomer(stripeCustomerId) // Set customer ID
//                                .setAmount(amountInCents) // already in cents
//                                .setCurrency("usd") // Change as per your currency
//                                .setPaymentMethod(paymentMethodId) // Use the saved card
//                                .setConfirm(true) // Confirm payment immediately
//                                .setOffSession(
//                                        true) // Use for subscriptions to charge without user interaction
//                                .build();
//
//                PaymentIntent paymentIntent = PaymentIntent.create(params);
//                System.out.println(
//                        "Payment successful. PaymentIntent ID: " + paymentIntent.getId());
//
//                Payment payment = new Payment();
//                payment.setPaymentStatus(PaymentStatus.PENDING);
//                Long invoiceSeq = invoiceService.getNextInvoiceSequence();
//                payment.setPaymentId("INV-" + invoiceSeq);
//                payment.setPaymentType(PaymentType.CREDIT_CARD);
//                payment.setDescription("Subscription Payment");
//                payment.setCompanyId(companyId);
//                payment.setAmount(totalAmount.doubleValue());
//                payment.setPerson(increasedPerson);
//                applyPaymentBillingPeriod(payment, currentSubscription);
//                payment.setPlanSelected(SubscriptionPlan.ANNUAL);
//                payment.setTransactionDate(LocalDateTime.now());
//                payment.setPaymentIntentId(paymentIntent.getId());
//                if (paymentIntent.getLatestCharge() != null) {
//                  payment.setChargeId(paymentIntent.getLatestCharge()); // charge ID string
//                }
//
//                // Set invoiceId from subscription's invoice id
//                payment.setInvoiceId(paymentIntent.getInvoice());
//
//                paymentRepository.save(payment);
//              } else {
//                log.info("No charge required for companyId={}; activating upcoming plan", companyId);
//              }
//
//              upcomingSubscription.setStatus(SubscriptionEnum.ACTIVE);
//              alignToCurrentBillingPeriod(upcomingSubscription, currentSubscription);
//              preserveUpcomingPlanName(upcomingSubscription, currentSubscription);
//              subscriptionRepository.save(upcomingSubscription);
//            } else {
//              throw new Exception("Stripe Customer ID or Payment Method ID is missing");
//            }
//          } else {
//            throw new PlanDowngradeException("Cannot Process Request");
//          }
//        }
//      }
//    }
//  }
//  public void startUpcomingSubscriptionStripe(Long companyId, String companyName, String email)
//      throws PlanDowngradeException, Exception {
//    List<com.quantumai.customer.entity.Subscription> subscriptionList =
//        subscriptionRepository.findByCompanyId(companyId);
//    Optional<com.quantumai.customer.entity.Subscription> optionalUpcomingPlan =
//        subscriptionRepository.findByCompanyIdAndStatus(companyId, SubscriptionEnum.UPCOMING);
//    Optional<com.quantumai.customer.entity.Subscription> optionalCurrentPlan =
//        subscriptionRepository.findByCompanyIdAndStatus(companyId, SubscriptionEnum.ACTIVE);
//
//
//
//
//    if (optionalUpcomingPlan.isPresent()) {
//
//      Optional<CustomerStripeDetails> optionalCustomerStripeDetails =
//          customerStripeDetailsRepository.findByCompanyId(companyId);
//      if (optionalCustomerStripeDetails.isPresent()) {
//
//        if (optionalCurrentPlan.isPresent()) {
//          com.quantumai.customer.entity.Subscription currentSubscription =
//              optionalCurrentPlan.get();
//          com.quantumai.customer.entity.Subscription upcomingSubscription =
//              optionalUpcomingPlan.get();
//          System.out.println(
//              "=======> Current Person "
//                  + currentSubscription.getPerson()
//                  + " Upcoming Person "
//                  + upcomingSubscription.getPerson());
//          if (currentSubscription.getSubscriptionPlan() == SubscriptionPlan.MONTHLY
//              && upcomingSubscription.getSubscriptionPlan() == SubscriptionPlan.MONTHLY
//              && upcomingSubscription.getPerson() >= currentSubscription.getPerson()) {
//
//            String stripeCustomerId = optionalCustomerStripeDetails.get().getCustomerId();
//            String paymentMethodId = optionalCustomerStripeDetails.get().getPaymentMethodId();
//            Double amountPerPerson;
//            Long totalAmount;
//            if(currentSubscription.getSubscriptionName().equals("Growth") && upcomingSubscription.getSubscriptionName().equals("Scale")){
//              int currentSeats = currentSubscription.getPerson();
//              int upcomingSeats = upcomingSubscription.getPerson();
//              double total = 0;
//              // Existing seats pay the price difference for the plan upgrade
//              double upgradeCost = currentSeats * (scaleMonthlyPrice - growthMonthlyPrice);
//
//              // Newly added seats pay the full new plan price
//              int addedSeats = Math.max(0, upcomingSeats - currentSeats);
//              double newSeatsCost = addedSeats * scaleMonthlyPrice;
//
//              total = upgradeCost + newSeatsCost;
//              totalAmount=BigDecimal.valueOf(total).longValue();
//
//
//
//            }
//           else if((currentSubscription.getSubscriptionName().equals("Scale") && upcomingSubscription.getSubscriptionName().equals("Scale")&&(upcomingSubscription.getPerson().equals(currentSubscription.getPerson())))||(currentSubscription.getSubscriptionName().equals("Growth") && upcomingSubscription.getSubscriptionName().equals("Growth")&&(upcomingSubscription.getPerson().equals(currentSubscription.getPerson())))||(currentSubscription.getSubscriptionName().equals("Scale") && upcomingSubscription.getSubscriptionName().equals("Growth"))){
//              throw new PlanDowngradeException("Cannot Process Request");
//
//            }else{
//
//            // Get the saved payment method ID
//
//            amountPerPerson =
//                upcomingSubscription.getAmount() / upcomingSubscription.getPerson();
//            totalAmount =
//                (upcomingSubscription.getPerson() - currentSubscription.getPerson())
//                    * amountPerPerson.longValue();
//            }
//            long amountInCents = BigDecimal.valueOf(totalAmount)
//                    .multiply(BigDecimal.valueOf(100))
//                    .setScale(0, RoundingMode.HALF_UP)
//                    .longValueExact();
//
//
//
//            if (amountInCents < 50) {
//              // Nothing (or too little) to charge now: skip the PaymentIntent
//              // and just update the subscription / handle at next invoice
//              return;
//            }
//
//            if (stripeCustomerId != null && paymentMethodId != null) {
//              // Call function to create payment
//              PaymentIntentCreateParams params =
//                  PaymentIntentCreateParams.builder()
//                      .setCustomer(stripeCustomerId) // Set customer ID
//                      .setAmount(totalAmount * 100) // Convert amount to cents
//                      .setCurrency("usd") // Change as per your currency
//                      .setPaymentMethod(paymentMethodId) // Use the saved card
//                      .setConfirm(true) // Confirm payment immediately
//                      .setOffSession(
//                          true) // Use for subscriptions to charge without user interaction
//                      .build();
//              log.info("PaymentIntentCreateParams: " + params.toString());
//              PaymentIntent paymentIntent = PaymentIntent.create(params);
//              // Off-session confirm has no subscription invoice, so invoice.payment_succeeded
//              // never fires. Apply the result here; the webhook often arrives before commit.
//              if (!"succeeded".equals(paymentIntent.getStatus())) {
//                throw new Exception(
//                    "Payment was not completed. Status: " + paymentIntent.getStatus());
//              }
//              System.out.println("Payment successful. PaymentIntent ID: " + paymentIntent.getId());
//
//              Payment payment = new Payment();
//              payment.setPaymentStatus(PaymentStatus.PAID);
//              Long invoiceSeq = invoiceService.getNextInvoiceSequence();
//              payment.setPaymentId("INV-"+invoiceSeq);
//              payment.setPaymentType(PaymentType.CREDIT_CARD);
//              payment.setDescription("Subscription Payment");
//              payment.setCompanyId(companyId);
//              payment.setAmount(totalAmount.doubleValue());
//              payment.setPlanSelected(SubscriptionPlan.MONTHLY);
//              payment.setPerson(upcomingSubscription.getPerson() - currentSubscription.getPerson());
//              payment.setTransactionDate(LocalDateTime.now());
//              applyPaymentBillingPeriod(payment, currentSubscription);
//
//              payment.setPaymentIntentId(paymentIntent.getId());
//              if (paymentIntent.getLatestCharge() != null&& paymentIntent.getLatestChargeObject()!=null) {
//                payment.setChargeId(paymentIntent.getLatestChargeObject().getId());
//              }
//
//              payment.setInvoiceId(paymentIntent.getInvoice());
//              paymentRepository.save(payment);
//
//              upcomingSubscription.setStatus(SubscriptionEnum.ACTIVE);
//              alignToCurrentBillingPeriod(upcomingSubscription, currentSubscription);
//              preserveUpcomingPlanName(upcomingSubscription, currentSubscription);
//              subscriptionRepository.save(upcomingSubscription);
//              subscriptionRepository.delete(currentSubscription);
//            } else {
//              throw new Exception("Stripe Customer ID or Payment Method ID is missing");
//            }
//          } else if (currentSubscription.getSubscriptionPlan() == SubscriptionPlan.ANNUAL
//              && upcomingSubscription.getSubscriptionPlan() == SubscriptionPlan.ANNUAL
//              && upcomingSubscription.getPerson() > currentSubscription.getPerson()) {
//
//            String stripeCustomerId = optionalCustomerStripeDetails.get().getCustomerId();
//
//            // Get the saved payment method ID
//            String paymentMethodId = optionalCustomerStripeDetails.get().getPaymentMethodId();
//            //            int
//            // leftMonths=currentSubscription.getExpiryDate().getMonthValue()-LocalDate.now().getMonthValue();
//            long leftMonths =
//                ChronoUnit.MONTHS.between(
//                    LocalDate.now().withDayOfMonth(1),
//                    currentSubscription.getExpiryDate().withDayOfMonth(1));
//            long amount =
//                (upcomingSubscription.getAmount().longValue() * leftMonths)
//                    / (12L * upcomingSubscription.getPerson());
//            int increasedPerson =
//                upcomingSubscription.getPerson() - currentSubscription.getPerson();
//            System.out.println(
//                "leftMonths-->"
//                    + leftMonths
//                    + "Amount---------->"
//                    + amount
//                    + " increasedPerson--->"
//                    + increasedPerson);
//            if (stripeCustomerId != null && paymentMethodId != null) {
//              // Call function to create payment
//              PaymentIntentCreateParams params =
//                  PaymentIntentCreateParams.builder()
//                      .setCustomer(stripeCustomerId) // Set customer ID
//                      .setAmount(amount * 100 * increasedPerson) // Convert amount to cents
//                      .setCurrency("usd") // Change as per your currency
//                      .setPaymentMethod(paymentMethodId) // Use the saved card
//                      .setConfirm(true) // Confirm payment immediately
//                      .setOffSession(
//                          true) // Use for subscriptions to charge without user interaction
//                      .build();
//
//              PaymentIntent paymentIntent = PaymentIntent.create(params);
//              System.out.println("Payment successful. PaymentIntent ID: " + paymentIntent.getId());
//
//              Payment payment = new Payment();
//              payment.setPaymentStatus(PaymentStatus.PENDING);
//              Long invoiceSeq = invoiceService.getNextInvoiceSequence();
//              payment.setPaymentId("INV-"+invoiceSeq);
//              payment.setPaymentType(PaymentType.CREDIT_CARD);
//              payment.setDescription("Subscription Payment");
//              payment.setCompanyId(companyId);
//              payment.setAmount(amount * 1.00 * increasedPerson);
//              payment.setPerson(increasedPerson);
//              applyPaymentBillingPeriod(payment, currentSubscription);
//              payment.setPlanSelected(SubscriptionPlan.ANNUAL);
//              payment.setTransactionDate(LocalDateTime.now());
//              payment.setPaymentIntentId(paymentIntent.getId());
//              if (paymentIntent.getLatestCharge() != null) {
//                payment.setChargeId(paymentIntent.getLatestChargeObject().getId());
//              }
//
//              // Set invoiceId from subscription’s invoice id
//
//                payment.setInvoiceId(paymentIntent.getInvoice());
//
//              paymentRepository.save(payment);
//
//              upcomingSubscription.setStatus(SubscriptionEnum.ACTIVE);
//              alignToCurrentBillingPeriod(upcomingSubscription, currentSubscription);
//              preserveUpcomingPlanName(upcomingSubscription, currentSubscription);
//              subscriptionRepository.save(upcomingSubscription);
//            } else {
//              throw new Exception("Stripe Customer ID or Payment Method ID is missing");
//            }
//          }
//
//         else {
//            throw new PlanDowngradeException("Cannot Process Request");
//          }
//        }
//      }
//    }
//  }

  /** Called after Stripe confirms payment (webhook) or when no charge is required. */
  public void activateUpcomingSubscriptionOnPaymentSuccess(Long companyId) {
    Optional<com.quantumai.customer.entity.Subscription> optionalUpcoming =
        subscriptionRepository.findByCompanyIdAndStatus(companyId, SubscriptionEnum.UPCOMING);
    Optional<com.quantumai.customer.entity.Subscription> optionalCurrent =
        subscriptionRepository.findByCompanyIdAndStatus(companyId, SubscriptionEnum.ACTIVE);
    if (optionalUpcoming.isEmpty() || optionalCurrent.isEmpty()) {
      return;
    }
    com.quantumai.customer.entity.Subscription upcomingSubscription = optionalUpcoming.get();
    com.quantumai.customer.entity.Subscription currentSubscription = optionalCurrent.get();
    alignToCurrentBillingPeriod(upcomingSubscription, currentSubscription);
    preserveUpcomingPlanName(upcomingSubscription, currentSubscription);
    upcomingSubscription.setStatus(SubscriptionEnum.ACTIVE);
    subscriptionRepository.save(upcomingSubscription);
    if (currentSubscription.getSubscriptionPlan() == SubscriptionPlan.MONTHLY) {
      subscriptionRepository.delete(currentSubscription);
    } else {
      currentSubscription.setStatus(SubscriptionEnum.EXPIRED);
      subscriptionRepository.save(currentSubscription);
    }
  }

  /** Keep the active subscription's billing window when starting an upcoming plan mid-cycle. */
  private static void alignToCurrentBillingPeriod(
      com.quantumai.customer.entity.Subscription upcoming,
      com.quantumai.customer.entity.Subscription current) {
    if (upcoming == null || current == null) {
      return;
    }
    upcoming.setSubscriptionDate(current.getSubscriptionDate());
    upcoming.setExpiryDate(current.getExpiryDate());
    upcoming.setStripeCustomerId(current.getStripeCustomerId());
    upcoming.setStripeSubscriptionId(current.getStripeSubscriptionId());
  }

  private static void applyPaymentBillingPeriod(
      Payment payment, com.quantumai.customer.entity.Subscription current) {
    if (payment == null || current == null) {
      return;
    }
    LocalDate periodStart = current.getSubscriptionDate();
    LocalDate periodEnd = current.getExpiryDate();
    if (periodStart != null) {
      payment.setStartDate(periodStart.atStartOfDay());
    }
    if (periodEnd != null) {
      payment.setEndDate(periodEnd.atTime(23, 59, 59));
    }
  }

  /** Keep the plan name chosen when the UPCOMING subscription was created (e.g. Scale). */
  private static void preserveUpcomingPlanName(
      com.quantumai.customer.entity.Subscription upcoming,
      com.quantumai.customer.entity.Subscription current) {
    if (upcoming == null) {
      return;
    }
    String upcomingName = upcoming.getSubscriptionName();
    if (upcomingName != null && !upcomingName.isBlank()) {
      return;
    }
    if (current != null
        && current.getSubscriptionName() != null
        && !current.getSubscriptionName().isBlank()) {
      upcoming.setSubscriptionName(current.getSubscriptionName());
    }
  }
}
