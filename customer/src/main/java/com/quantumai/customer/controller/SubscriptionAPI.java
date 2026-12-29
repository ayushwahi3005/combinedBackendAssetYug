package com.quantumai.customer.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;


import com.quantumai.customer.dto.SubscriptionDTO;
import com.quantumai.customer.entity.*;
import com.quantumai.customer.repository.CompanyInformationRepository;
import com.quantumai.customer.repository.SubscriptionRepository;
import com.quantumai.customer.repository.UsersRepository;
import com.quantumai.customer.service.SubscriptionService;
import com.quantumai.customer.service.TrialService;
import com.quantumai.customer.exception.PaymentActionRequiredException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import java.util.Map;
import java.util.HashMap;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.checkerframework.checker.units.qual.A;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

@CrossOrigin(
        origins = {
                "http://localhost:4200",
                "http://assetyugg.com.s3-website-us-east-1.amazonaws.com"
        },
        allowedHeaders = {"device-id", "Content-Type", "Authorization"}
)
@RestController
@RequestMapping("/subscription")
@Tag(name = "Subscription", description = "Subscription Management API")
public class SubscriptionAPI {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionAPI.class);
    @Autowired private SubscriptionService subscriptionService;

  @Autowired private CompanyInformationRepository companyInformationRepository;

  @Autowired private SubscriptionRepository subscriptionRepository;
  @Autowired private UsersRepository usersRepository;
  @Autowired private TrialService trialService;

  @Operation(summary = "Add Subscription", description = "Endpoint to add subscription")
  @PostMapping("/add")
  public void addSubscription(@RequestBody SubscriptionDTO subscriptionDTO) {
    //        System.out.println("----------->"+subscriptionDTO);
    subscriptionService.addSubscription(subscriptionDTO);
  }

  @Operation(summary = "Update Subscription", description = "Endpoint to update subscription")
  @PostMapping("/update")
  public void updateSubscription(@RequestBody SubscriptionDTO subscriptionDTO) {
    //        System.out.println("----------->"+subscriptionDTO);
    subscriptionService.updateSubscription(subscriptionDTO);
  }

  @Operation(summary = "Current Subscription", description = "Endpoint to current subscription")
  @GetMapping("/currentSubscription/{companyId}")
  public Subscription currentSubscription(@PathVariable Long companyId) {
    //
    // System.out.println("----------->"+subscriptionService.getCurrentSubscription(companyId).getSubscriptionDate());
    //
    // System.out.println("----------->"+subscriptionService.getCurrentSubscription(companyId).getExpiryDate());
    System.out.println("----------->" + subscriptionService.getCurrentSubscription(companyId));
    return subscriptionService.getCurrentSubscription(companyId);
  }

  @Operation(summary = "Get All Subscription", description = "Endpoint to get all subscription")
  @GetMapping("/getAllSubscription/{companyId}")
  public List<Subscription> getAllSubscription(@PathVariable Long companyId) {
    //
    // System.out.println("----------->"+subscriptionService.getCurrentSubscription(companyId).getSubscriptionDate());
    //
    // System.out.println("----------->"+subscriptionService.getCurrentSubscription(companyId).getExpiryDate());

    return subscriptionService.getAllSubscription(companyId);
  }

  @Operation(summary = "Delete Upcoming Subscription", description = "Endpoint to delete upcoming subscription")
  @DeleteMapping("/deleteUpcomingSubscription/{companyId}/{email}")
  public void deleteUpcomingSubscription(
      @PathVariable Long companyId, @PathVariable String email)
      throws Exception {
    //
    Optional<CompanyInformation> companyInformation=companyInformationRepository.findById(companyId);
    // System.out.println("----------->"+subscriptionService.getCurrentSubscription(companyId).getSubscriptionDate());
    //
    // System.out.println("----------->"+subscriptionService.getCurrentSubscription(companyId).getExpiryDate());
    companyInformation.ifPresent((data)->{
        try {
            subscriptionService.deleteUpcomingSubscription(companyId, data.getCompanyName(), email);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    });


  }

  @Operation(summary = "Start Upcoming Subscription", description = "Start an upcoming plan or seat change immediately")
  @GetMapping("/startUpcomingSubscription/{companyId}/{email}")
  public ResponseEntity<Map<String, String>> startUpcomingSubscription(
      @PathVariable Long companyId, @PathVariable String email) throws Exception {

    Optional<CompanyInformation> companyInformation = companyInformationRepository.findById(companyId);
    if (companyInformation.isEmpty()) {
      return ResponseEntity.status(HttpStatus.NOT_FOUND)
          .body(Map.of("status", "ERROR", "message", "Company was not found."));
    }

    try {
      subscriptionService.startUpcomingSubscription(
          companyId, companyInformation.get().getCompanyName(), email);
      return ResponseEntity.ok(
          Map.of("status", "SUCCESS", "message", "Subscription change applied."));
    } catch (PaymentActionRequiredException e) {
      Map<String, String> response = new HashMap<>();
      response.put("status", "REQUIRES_ACTION");
      response.put("message", e.getMessage());
      response.put("clientSecret", e.getClientSecret());
      response.put("paymentIntentId", e.getPaymentIntentId());
      return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
    } catch (Exception e) {
      return ResponseEntity.status(HttpStatus.BAD_REQUEST)
          .body(Map.of("status", "ERROR", "message", e.getMessage()));
    }
  }

    @Operation(summary = "Is Subscription Valid", description = "Endpoint to is subscription valid")
    @GetMapping("/subscription-valid/{companyId}")
    public boolean isSubscriptionValid(
            @PathVariable Long companyId)
            throws Exception {
      log.info("Subscription-valid is calling");
        if (trialService.isTrialActiveForCompany(companyId)) {
            return true;
        }
        Optional<Subscription> subscription=subscriptionRepository.findByCompanyIdAndStatus(companyId,SubscriptionEnum.ACTIVE);
        long activeUserCount = usersRepository.countByCompanyIdAndStatus(companyId, StatusEnum.active);
        return subscription
                .filter(value -> value.getExpiryDate() != null
                        && !value.getExpiryDate().isBefore(java.time.LocalDate.now()))
                .map(value -> value.getPerson() != null && value.getPerson() >= activeUserCount)
                .orElse(false);

    }
}
