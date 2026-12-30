package com.quantumai.customer.service;

import com.quantumai.customer.entity.CustomerStripeDetails;
import com.quantumai.customer.entity.Payment;
import com.quantumai.customer.entity.SubscriptionEnum;
import com.quantumai.customer.entity.SubscriptionPlan;
import com.quantumai.customer.entity.enums.SubscriptionName;
import com.quantumai.customer.repository.CustomerStripeDetailsRepository;
import com.quantumai.customer.repository.PaymentRepository;
import com.quantumai.customer.repository.SubscriptionRepository;
import com.stripe.Stripe;
import com.stripe.exception.StripeException;
import com.stripe.model.*;
import com.stripe.param.CustomerListParams;
import com.stripe.param.PaymentMethodListParams;
import com.stripe.param.SubscriptionCreateParams;
import jakarta.annotation.PostConstruct;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class StripeService {

  private static final Logger log = LoggerFactory.getLogger(StripeService.class);
  @Value("${stripe.secret.key}")
  private String secretKey;

  private final String  growthMonthlyPriceId = "price_1UJwA1DbrtjFAyfvqM29jV3C"; // Replace with your actual price ID for growth monthly
  private final String growthYearlyPriceId = "price_1UJwAYDbrtjFAyfvmw16s1M8"; // Replace with your actual price ID for growth yearly
  private final String ScaleMonthlyPriceId = "price_1UJveLDbrtjFAyfvoDifD1JJ"; // Replace with your actual price ID for scale monthly
  private final String ScaleYearlyPriceId = "price_1UJveuDbrtjFAyfvEOWIVwyx"; // Replace with your actual price ID for scale yearly

  @Autowired private CustomerStripeDetailsRepository customerStripeDetailsRepository;

  @Autowired private SubscriptionRepository subscriptionRepository;

  @Autowired private PaymentRepository paymentRepository;

  @PostConstruct
  public void init() {
    if (secretKey == null || secretKey.isEmpty()) {
      throw new IllegalStateException("Stripe Secret Key is not set!");
    }
    Stripe.apiKey = secretKey;
  }

  public void saveCard(
      String paymentMethodId, String customerEmail, String cardholderName, Long companyId)
      throws StripeException {
    Stripe.apiKey = secretKey;

    Customer customer = findCustomerByEmail(customerEmail); // ✅ Check for existing customer
    String myCustomerId = null;
    String stripeCustomerId=null;
    if (customer == null) {
      // ✅ If no customer exists, create a new one
      Map<String, Object> customerParams = new HashMap<>();
      customerParams.put("email", customerEmail);
      customerParams.put("name", cardholderName);
      customer = Customer.create(customerParams);
    } else {
      // ✅ If customer exists, update name (optional)
      //      myCustomerId
      //       customerStripeDetailsRepository.save(customerStripeDetails);
      Optional<CustomerStripeDetails> optionalcustomerStripeDetails =
          customerStripeDetailsRepository.findByCompanyId(companyId);
      if (optionalcustomerStripeDetails.isPresent()) {
        myCustomerId = optionalcustomerStripeDetails.get().getId();
        stripeCustomerId=optionalcustomerStripeDetails.get().getCustomerId();
      }
        try {
            removeAllCards(stripeCustomerId);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        Map<String, Object> updateParams = new HashMap<>();
      updateParams.put("name", cardholderName); // Update name if changed
      customer.update(updateParams);
    }

    // ✅ Attach the new Payment Method to the existing/new Customer
    PaymentMethod paymentMethod = PaymentMethod.retrieve(paymentMethodId);
    paymentMethod.attach(Map.of("customer", customer.getId()));

    // Set as default payment method for invoices
    Map<String, Object> invoiceSettings = new HashMap<>();
    invoiceSettings.put("default_payment_method", paymentMethod.getId());
    Map<String, Object> params = new HashMap<>();
    params.put("invoice_settings", invoiceSettings);
    customer.update(params);

    // ✅ Update PaymentMethod with latest Cardholder Name
    Map<String, Object> billingDetails = new HashMap<>();
    billingDetails.put("name", cardholderName); // ✅ Add cardholder name
    Map<String, Object> updatePaymentParams = new HashMap<>();
    updatePaymentParams.put("billing_details", billingDetails);
    paymentMethod.update(updatePaymentParams);
    Optional<CustomerStripeDetails> existingCustomerDetails =
            customerStripeDetailsRepository.findByCompanyId(companyId);

    if (existingCustomerDetails.isEmpty() || !hasActiveSubscription(customer.getId())) {
      Subscription subscription = createSubscription(customer.getId(), companyId);
      CustomerStripeDetails customerStripeDetails = new CustomerStripeDetails();
      customerStripeDetails.setId(myCustomerId);
      customerStripeDetails.setCompanyId(companyId);
      customerStripeDetails.setCustomerId(customer.getId());
      customerStripeDetails.setPaymentMethodId(paymentMethod.getId());
      customerStripeDetails.setFirstName(cardholderName);
      customerStripeDetails.setEmail(customerEmail);
      customerStripeDetailsRepository.save(customerStripeDetails);
    }
    // ✅ Store in MongoDB


    System.out.println("Card saved successfully for customer ID: " + customer.getId());
  }
  private boolean hasActiveSubscription(String customerId) throws StripeException {
    Map<String, Object> params = new HashMap<>();
    params.put("customer", customerId);

    // Retrieve all subscriptions for the customer
    SubscriptionCollection subscriptions = Subscription.list(params);

    // Check for either active or trialing subscriptions
    for (Subscription sub : subscriptions.getData()) {
      String status = sub.getStatus();
      if ("active".equals(status) || "trialing".equals(status)) {
        return true; // Found an existing active/trial subscription
      }
    }
    return false;
  }
  public void removeAllCards(String customerId) throws Exception {
    Stripe.apiKey = secretKey;

    // 1️⃣ List all card payment methods for the customer
    Map<String, Object> params = new HashMap<>();
    params.put("customer", customerId);
    params.put("type", "card");
    System.out.println("Customer ID Stripe: "+customerId);
    PaymentMethodCollection paymentMethods = PaymentMethod.list(params);

    // 2️⃣ Iterate and detach each one
    for (PaymentMethod method : paymentMethods.getData()) {
      String paymentMethodId = method.getId();
      System.out.println("Removing card: " + paymentMethodId);

      // Detach the card from the customer
      method.detach();

      // Optionally, call your removeCard(paymentMethodId) if it has extra logic
      // removeCard(paymentMethodId);
    }

    System.out.println("✅ All cards removed for customer: " + customerId);
  }
  public List<Map<String, Object>> getCustomerCards(Long customerId) throws StripeException {
    Stripe.apiKey = secretKey;
    Optional<CustomerStripeDetails> customerStripeDetails =
        customerStripeDetailsRepository.findByCompanyId(customerId);
    if (customerStripeDetails.isEmpty()) return null;
    // ✅ 1️⃣ Fetch saved cards for the customer
    PaymentMethodListParams params =
        PaymentMethodListParams.builder()
            .setCustomer(customerStripeDetails.get().getCustomerId())
            .setType(PaymentMethodListParams.Type.CARD)
            .build();

    List<PaymentMethod> paymentMethods = PaymentMethod.list(params).getData();

    // ✅ 2️⃣ Explicitly define the map to avoid type inference issues
    return paymentMethods.stream()
        .map(
            pm -> {
              Map<String, Object> cardDetails = new HashMap<>();
              cardDetails.put("id", pm.getId());
              cardDetails.put("brand", pm.getCard().getBrand());
              cardDetails.put("last4", pm.getCard().getLast4());
              cardDetails.put("expMonth", pm.getCard().getExpMonth());
              cardDetails.put("expYear", pm.getCard().getExpYear());
              return cardDetails;
            })
        .collect(Collectors.toList());
  }

  public void removeCard(String paymentMethodId) throws StripeException {
    Stripe.apiKey = secretKey;

    // ✅ Retrieve PaymentMethod
    PaymentMethod paymentMethod = PaymentMethod.retrieve(paymentMethodId);

    // ✅ Detach from Customer
    try {
      paymentMethod.detach();
    }
    catch (Exception e){
      System.out.println("PaymentMethod Not Attached "+e);
    }
    Optional<CustomerStripeDetails> customerStripeDetails =
        customerStripeDetailsRepository.findByPaymentMethodId(paymentMethodId);
    if (customerStripeDetails.isPresent()) {
      CustomerStripeDetails myCustomerStripeDetails = customerStripeDetails.get();
      myCustomerStripeDetails.setPaymentMethodId(null);
      customerStripeDetailsRepository.save(myCustomerStripeDetails);
    }

    System.out.println("Card removed successfully from customer ID: " + paymentMethodId);
  }

  public Customer findCustomerByEmail(String email) throws StripeException {
    String startingAfter = null;

    while (true) { // ✅ Loop through all customers using pagination
      CustomerListParams.Builder paramsBuilder = CustomerListParams.builder().setLimit(100L);
      if (startingAfter != null) {
        paramsBuilder.setStartingAfter(startingAfter);
      }

      List<Customer> customers = Customer.list(paramsBuilder.build()).getData();

      for (Customer customer : customers) {
        if (customer.getEmail().equalsIgnoreCase(email)) {
          return customer; // ✅ Found the customer, return it
        }
      }

      if (customers.size() < 100) {
        break; // ✅ No more customers left, stop the loop
      }

      startingAfter = customers.get(customers.size() - 1).getId(); // ✅ Move to the next page
    }

    return null; // ❌ No customer found
  }

  private Subscription createSubscription(String customerId, Long companyId)
      throws StripeException {
    Optional<com.quantumai.customer.entity.Subscription> subscriptionOptional =
        subscriptionRepository.findByCompanyIdAndStatus(companyId, SubscriptionEnum.ACTIVE);

    if (subscriptionOptional.isPresent()) {
      ZonedDateTime nextBillingDate;
      String priceAmountTag;
      SubscriptionPlan plan = subscriptionOptional.get().getSubscriptionPlan();
      SubscriptionName subscriptionName = SubscriptionName.valueOf(subscriptionOptional.get().getSubscriptionName()) ;
      LocalDate expiryDate = subscriptionOptional.get().getExpiryDate();

      // ✅ Convert `LocalDate` to `ZonedDateTime`
      nextBillingDate =
          ZonedDateTime.of(
              expiryDate.getYear(),
              expiryDate.getMonthValue(),
              expiryDate.getDayOfMonth(), // Year-Month-Day
              0,
              0,
              0,
              0, // Hours-Minutes-Seconds-Nanoseconds
              ZoneId.of("UTC") // Time Zone
              );
      if(  subscriptionName == SubscriptionName.Scale) {
        if (plan == SubscriptionPlan.MONTHLY) {
          priceAmountTag = ScaleMonthlyPriceId;
        } else {
          priceAmountTag = ScaleYearlyPriceId;
        }

      }
      else {
        if (plan == SubscriptionPlan.MONTHLY) {
          priceAmountTag = growthMonthlyPriceId;
        } else {
          priceAmountTag = growthYearlyPriceId;
        }
      }

      // ✅ Ensure `trial_end` does not exceed Stripe's 5-year restriction
      long trialEndTimestamp = nextBillingDate.toEpochSecond();
      long maxAllowedTimestamp = ZonedDateTime.now(ZoneId.of("UTC")).plusYears(5).toEpochSecond();
      if (trialEndTimestamp > maxAllowedTimestamp) {
        trialEndTimestamp = maxAllowedTimestamp;
      }

      SubscriptionCreateParams params =
          SubscriptionCreateParams.builder()
              .setCustomer(customerId)
              .addItem(
                  SubscriptionCreateParams.Item.builder()
                      .setPrice(priceAmountTag)
                      .setQuantity(subscriptionOptional.get().getPerson().longValue())
                      .build())
              .setTrialEnd(trialEndTimestamp) // ✅ Billing starts exactly on expiry date
              .setPaymentBehavior(SubscriptionCreateParams.PaymentBehavior.DEFAULT_INCOMPLETE)
              .addExpand("latest_invoice.payment_intent")
              .build();

      return Subscription.create(params);
    }
    return null;
  }
  public Map<String, Object> getCardLast4Digits(String paymentId) throws Exception {
    Map<String, Object> response = new HashMap<>();

    Optional<Payment> optionalPayment=paymentRepository.findByPaymentId(paymentId);

    if(optionalPayment.isPresent()) {
      log.info(optionalPayment.toString());
      try {
        // Retrieve the payment intent
        PaymentIntent paymentIntent = PaymentIntent.retrieve(optionalPayment.get().getPaymentIntentId());
        log.info(paymentIntent.getPaymentMethod().toString());
        if (paymentIntent.getPaymentMethod() != null) {
          // Retrieve the payment method details
          PaymentMethod paymentMethod = PaymentMethod.retrieve(
                  paymentIntent.getPaymentMethod().toString()
          );

          if (paymentMethod.getCard() != null) {
            PaymentMethod.Card card = paymentMethod.getCard();

            Map<String, Object> paymentMethodMap = new HashMap<>();
            Map<String, Object> cardMap = new HashMap<>();
            cardMap.put("last4", card.getLast4());
            cardMap.put("brand", card.getBrand());
            cardMap.put("expMonth", card.getExpMonth());
            cardMap.put("expYear", card.getExpYear());

            paymentMethodMap.put("card", cardMap);
            response.put("payment_method", paymentMethodMap);
            response.put("cardProvider", card.getBrand());
            response.put("subscriptionName", optionalPayment.get().getSubscriptionName());
          }
        } else {
          response.put("payment_method", null);
        }
      } catch (Exception e) {
        throw new Exception("Failed to retrieve payment intent: " + e.getMessage());
      }
    }

    return response;
  }
}
