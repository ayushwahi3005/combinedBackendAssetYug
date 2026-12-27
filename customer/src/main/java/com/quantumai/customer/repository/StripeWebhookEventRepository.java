package com.quantumai.customer.repository;

import com.quantumai.customer.entity.StripeWebhookEvent;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface StripeWebhookEventRepository extends MongoRepository<StripeWebhookEvent, String> {}
