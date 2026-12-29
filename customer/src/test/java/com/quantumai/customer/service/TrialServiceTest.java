package com.quantumai.customer.service;

import com.quantumai.customer.entity.TrialStatus;
import com.quantumai.customer.repository.TrialStatusRepository;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TrialServiceTest {

    @Mock
    private TrialStatusRepository trialStatusRepository;

    @InjectMocks
    private TrialService trialService;

    @Test
    void isTrialActiveForCompanyReturnsTrueDuringActiveTrial() {
        TrialStatus trial = new TrialStatus();
        trial.setTrialActive(true);
        trial.setTrialExpired(false);
        trial.setTrialStartDate(LocalDateTime.now().minusDays(1));
        trial.setTrialEndDate(LocalDateTime.now().plusDays(1));
        when(trialStatusRepository.findByCompanyId(42L)).thenReturn(Optional.of(trial));

        assertTrue(trialService.isTrialActiveForCompany(42L));
    }

    @Test
    void isTrialActiveForCompanyReturnsFalseBeforeTrialStarts() {
        TrialStatus trial = new TrialStatus();
        trial.setTrialActive(true);
        trial.setTrialExpired(false);
        trial.setTrialStartDate(LocalDateTime.now().plusDays(1));
        trial.setTrialEndDate(LocalDateTime.now().plusDays(2));
        when(trialStatusRepository.findByCompanyId(42L)).thenReturn(Optional.of(trial));

        assertFalse(trialService.isTrialActiveForCompany(42L));
    }

    @Test
    void isTrialActiveForCompanyReturnsFalseForExpiredTrial() {
        TrialStatus trial = new TrialStatus();
        trial.setTrialActive(true);
        trial.setTrialExpired(false);
        trial.setTrialStartDate(LocalDateTime.now().minusDays(1));
        trial.setTrialEndDate(LocalDateTime.now().minusSeconds(1));
        when(trialStatusRepository.findByCompanyId(42L)).thenReturn(Optional.of(trial));

        assertFalse(trialService.isTrialActiveForCompany(42L));
    }

    @Test
    void activeTrialIncludesStartBoundary() {
        LocalDateTime boundary = LocalDateTime.of(2026, 12, 29, 0, 0);
        TrialStatus trial = activeTrial(boundary, boundary.plusDays(1));

        assertTrue(TrialService.isWithinActiveTrialPeriod(trial, boundary));
    }

    @Test
    void activeTrialExcludesEndBoundary() {
        LocalDateTime boundary = LocalDateTime.of(2026, 12, 29, 0, 0);
        TrialStatus trial = activeTrial(boundary.minusDays(1), boundary);

        assertFalse(TrialService.isWithinActiveTrialPeriod(trial, boundary));
    }

    @Test
    void isTrialActiveForCompanyReturnsFalseWithoutTrialEndDate() {
        TrialStatus trial = new TrialStatus();
        trial.setTrialActive(true);
        trial.setTrialExpired(false);
        trial.setTrialStartDate(LocalDateTime.now().minusDays(1));
        when(trialStatusRepository.findByCompanyId(42L)).thenReturn(Optional.of(trial));

        assertFalse(trialService.isTrialActiveForCompany(42L));
    }

    private TrialStatus activeTrial(LocalDateTime start, LocalDateTime end) {
        TrialStatus trial = new TrialStatus();
        trial.setTrialActive(true);
        trial.setTrialExpired(false);
        trial.setTrialStartDate(start);
        trial.setTrialEndDate(end);
        return trial;
    }
}
