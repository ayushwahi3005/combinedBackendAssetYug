package com.quantumai.customer.service;

import com.quantumai.customer.dto.InspectionAnalyticsDTO;

public interface InspectionAnalyticsService {

  InspectionAnalyticsDTO.Dashboard getDashboard(Long companyId, InspectionAnalyticsDTO.Filters filters);

  InspectionAnalyticsDTO.PagedAssets getAssets(Long companyId, InspectionAnalyticsDTO.AssetQuery query);
}
