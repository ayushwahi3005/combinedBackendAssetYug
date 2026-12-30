package com.quantumai.customer.repository;

import com.quantumai.customer.entity.AssetInspectionFrequency;
import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface AssetInspectionFrequencyRepository
    extends MongoRepository<AssetInspectionFrequency, String>, CompanyScopedRepository {

  List<AssetInspectionFrequency> findByAssetId(String assetId);

  List<AssetInspectionFrequency> findByCompanyId(Long companyId);

  List<AssetInspectionFrequency> findByAssetIdAndInspectionTemplateId(
      String assetId, String inspectionTemplateId);

  void deleteByCompanyId(Long companyId);
}
