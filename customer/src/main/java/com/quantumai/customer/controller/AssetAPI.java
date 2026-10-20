package com.quantumai.customer.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;


import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.opencsv.CSVReader;
import com.opencsv.exceptions.CsvValidationException;
import com.quantumai.customer.dto.*;
import com.quantumai.customer.entity.*;
import com.quantumai.customer.entity.Notification;
import com.quantumai.customer.entity.enums.AuditAction;
import com.quantumai.customer.entity.enums.AuditModule;
import com.quantumai.customer.entity.enums.ImportHistoryRecordType;
import com.quantumai.customer.exception.*;
import com.quantumai.customer.repository.*;
import com.quantumai.customer.service.*;
import com.quantumai.customer.context.CompanyTimeZoneContext;
import com.quantumai.customer.util.AdvanceFilterUtils;
import com.quantumai.customer.util.CompanyTimeZoneUtils;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.io.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.modelmapper.ModelMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.*;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@CrossOrigin(
        origins = {
                "http://localhost:4200",
                "http://assetyugg.com.s3-website-us-east-1.amazonaws.com"
        },
        allowedHeaders = {"device-id", "Content-Type", "Authorization"}
)
@RestController
@RequestMapping("/assets")
@Slf4j
@Tag(name = "Asset", description = "Asset Management API")
public class AssetAPI {

  @Autowired private JavaMailSender emailSender;
  @Autowired private AssetsService assetsService;
  @Autowired private AssetExtraFieldNameRepository extraFieldNameRepository;
  @Autowired private AssetExtraFieldsRepository extraFieldsRepository;
  @Autowired private AssetsRepository assetsRepository;
  @Autowired private CompanyCustomerAPI companyCustomerAPI;
  @Autowired private CustomerService customerService;
  @Autowired private SubscriptionRepository subscriptionRepository;
  @Autowired private AssetCategoryRepository assetCategoryRepository;
  @Autowired private AssetCategoryInspectionRepository assetCategoryInspectionRepository;
  @Autowired private LocationRepository locationRepository;
  @Autowired private BinRepository binRepository;
  @Autowired private NotificationService notificationService;
  @Autowired private CompanyCustomerMandatoryFieldsRepository companyCustomerMandatoryFieldsRepository;
  @Autowired private AssetMandatoryFieldsRepository assetMandatoryFieldsRepository;
  @Autowired private AssetShowFieldsRepository assetShowFieldsRepository;
  @Autowired private UsersRepository usersRepository;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private AssetCheckInOutRepository assetCheckInOutRepository;
  @Autowired private CompanyCustomerRepository companyCustomerRepository;
  @Autowired private MongoTemplate mongoTemplate;
  @Autowired private ImportHistoryRepository importHistoryRepository;
  @Autowired private AssetUniqueFieldConfigurationRepository assetUniqueFieldConfigurationRepository;
  @Autowired private AssetQRRepository qrRepository;
  @Autowired private AuditService auditService;
  @Autowired private AssetCategoryInspectionInstanceRepository assetCategoryInspectionInstanceRepository;;
  @Autowired private AssetInspectionFrequencyRepository assetInspectionFrequencyRepository;
  @Autowired private AssetFileRepository assetFileRepository;
  @Autowired private TrialService trialService;
  @Autowired private CompanyInformationRepository companyInformationRepository;

  private final ModelMapper modelMapper = new ModelMapper();

  // ─── Health check (public) ────────────────────────────────────────────────

  @Operation(summary = "Working", description = "Endpoint to working")
  @GetMapping("/working")
  public String working() {
    return "Working";
  }

  // ─── Read endpoints ───────────────────────────────────────────────────────

  @Operation(summary = "Get Assets", description = "Endpoint to get assets")
  @GetMapping("/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public List<AssetsDTO> getAssets(@PathVariable Long companyId) {
    return assetsService.getAssetsDetails(companyId);
  }

  @Operation(summary = "Get Assets By Customer", description = "Endpoint to get assets by customer")
  @GetMapping("/getByCutomerId/{customerId}/{pageNumber}")
  @PreAuthorize("@appSecurity.canViewAny(authentication, 'assets')")
  public PaginatedResultDTO<String> getAssetsByCustomer(
          @PathVariable String customerId,
          @PathVariable(required = false) Integer pageNumber) {
    return assetsService.getAssetsDetailsByCustomerId(customerId, pageNumber);
  }

  @Operation(summary = "Get Asset", description = "Endpoint to get asset")
  @GetMapping("/getAsset/{id}")
  @PreAuthorize("@appSecurity.canViewAny(authentication, 'assets')")
  public AssetsDTO getAsset(@PathVariable String id) throws Exception {
    return assetsService.getAsset(id);
  }

  @Operation(summary = "Get Asset Details", description = "Endpoint to get asset details")
  @GetMapping("/getAssetDetails/{id}")
  @PreAuthorize("@appSecurity.canViewAny(authentication, 'assets')")
  public AssetsDTO getAssetDetails(@PathVariable String id) throws Exception {
    return assetsService.getAssetSpecific(id);
  }

  @Operation(summary = "Get Extra Fields", description = "Endpoint to get extra fields")
  @GetMapping("/getExtraFields/{id}")
  @PreAuthorize("@appSecurity.canViewAny(authentication, 'assets')")
  public List<AssetExtraFieldsDTO> getExtraFields(@PathVariable String id) {
    return assetsService.getExtraFields(id);
  }

  @Operation(summary = "Get Extra Field Name", description = "Endpoint to get extra field name")
  @GetMapping("/getExtraFieldName/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public List<AssetExtraFieldNameDTO> getExtraFieldName(@PathVariable Long companyId) {
    return assetsService.getAssetExtraField(companyId);
  }

  @Operation(summary = "Get Extra Field Name Value", description = "Endpoint to get extra field name value")
  @GetMapping("/getExtraFieldNameValue/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public Map<String, Map<String, String>> getExtraFieldNameValue(@PathVariable Long companyId) {
    return assetsService.getextraFieldList(companyId);
  }

  @Operation(summary = "Get Check In Out List", description = "Endpoint to get check in out list")
  @GetMapping("/getCheckInOutList/{assetId}")
  @PreAuthorize("@appSecurity.canViewAny(authentication, 'assets')")
  public ResponseEntity<List<AssetCheckInOutDTO>> getCheckInOutList(@PathVariable String assetId) {
    applyAssetCompanyTimeZone(assetId);
    return new ResponseEntity<>(assetsService.getCheckOutInList(assetId), HttpStatus.ACCEPTED);
  }

  @Operation(summary = "Get Check In Out List Paginated", description = "Endpoint to get paginated check-in/out history for an asset")
  @GetMapping("/getCheckInOutList/{assetId}/{pageNumber}/{pageSize}")
  @PreAuthorize("@appSecurity.canViewAny(authentication, 'assets')")
  public PaginatedResultDTO<AssetCheckInOutDetailsDTO> getCheckInOutListPaginated(
          @PathVariable String assetId,
          @PathVariable Integer pageNumber,
          @PathVariable Integer pageSize) {
    if (pageNumber == null) pageNumber = 0;
    if (pageSize == null) pageSize = 10;
    applyAssetCompanyTimeZone(assetId);
    return assetsService.getCheckOutInListPaginated(assetId, pageNumber, pageSize);
  }

  @Operation(summary = "Get Asset File", description = "Endpoint to get asset file")
  @GetMapping("/getFile/{assetId}")
  @PreAuthorize("@appSecurity.canViewAny(authentication, 'assets')")
  public List<AssetFileDTO> getAssetFile(@PathVariable String assetId) {
    return assetsService.getAssetFile(assetId);
  }

  @Operation(summary = "Get Asset File Paginated", description = "Endpoint to get asset files with pagination")
  @GetMapping("/getFile/{assetId}/{pageNumber}/{pageSize}")
  @PreAuthorize("@appSecurity.canViewAny(authentication, 'assets')")
  public PaginatedResultDTO<AssetFileDTO> getAssetFilePaginated(
          @PathVariable String assetId,
          @PathVariable Integer pageNumber,
          @PathVariable Integer pageSize) {
    if (pageNumber == null) pageNumber = 0;
    if (pageSize == null) pageSize = 10;
    return assetsService.getAssetFilePaginated(assetId, pageNumber, pageSize);
  }

  @Operation(summary = "Download File", description = "Endpoint to download file")
  @GetMapping("/getFile/download/{id}")
  @PreAuthorize("@appSecurity.canViewAny(authentication, 'assets')")
  public ResponseEntity<?> downloadFile(@PathVariable String id) {
    AssetFileDTO assetFileDTO = assetsService.downloadFile(id);
    return ResponseEntity.status(HttpStatus.OK)
            .contentType(MediaType.valueOf("json/object"))
            .body(assetFileDTO.getFile());
  }

  @Operation(summary = "Get Mandatory Fields", description = "Endpoint to get mandatory fields")
  @GetMapping("/getMandatoryFields/{name}/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public ResponseEntity<AssetMandatoryFields> getMandatoryFields(
          @PathVariable String name, @PathVariable Long companyId) {
    return ResponseEntity.ok(assetsService.getMandatoryFields(name, companyId));
  }

  @Operation(summary = "Get Show Fields", description = "Endpoint to get show fields")
  @GetMapping("/getShowFields/{name}/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public ResponseEntity<AssetShowFields> getShowFields(
          @PathVariable String name, @PathVariable Long companyId) {
    return ResponseEntity.ok(assetsService.getShowFields(name, companyId));
  }

  @Operation(summary = "Get All Mandatory Fields", description = "Endpoint to get all mandatory fields")
  @GetMapping("/getAllMandatoryFields/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public ResponseEntity<List<AssetMandatoryFields>> getAllMandatoryFields(@PathVariable Long companyId) {
    return ResponseEntity.ok(assetsService.getAllMandatoryFields(companyId));
  }

  @Operation(summary = "Get All Show Fields", description = "Endpoint to get all show fields")
  @GetMapping("/getAllShowFields/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public ResponseEntity<List<AssetShowFields>> getAllShowFields(@PathVariable Long companyId) {
    return ResponseEntity.ok(assetsService.getAllShowFields(companyId));
  }

  @Operation(summary = "Get Qrdata", description = "Endpoint to get qrdata")
  @GetMapping("/getQRData/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public ResponseEntity<AssetQR> getQRData(@PathVariable Long companyId) {
    return ResponseEntity.ok(assetsService.getQRData(companyId));
  }

  @Operation(summary = "Get All Asset Data", description = "Endpoint to get all asset data")
  @GetMapping("/getAllAssetData/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public PaginatedResultDTO<String> getAllAssetData(@PathVariable Long companyId) {
    return assetsService.getAllAssetDetails(companyId);
  }

  @Operation(summary = "Get Work Order From Asset", description = "Endpoint to get work order from asset")
  @GetMapping(value = "/searchAssetlist/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public List<String> getWorkOrderFromAsset(
          @PathVariable Long companyId,
          @RequestParam(name = "data") String search,
          @RequestParam(name = "category") String category) {
    return assetsService.searchedAssets(companyId, search, category);
  }

  @Operation(summary = "Get Sorted Work Order From Asset", description = "Endpoint to get sorted work order from asset")
  @GetMapping(value = "/sortAssetlist/{companyId}/{pageNumber}/{pageSize}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public PaginatedResultDTO<String> getSortedWorkOrderFromAsset(
          @PathVariable Long companyId,
          @PathVariable(required = false) Integer pageNumber,
          @PathVariable(required = false) Integer pageSize,
          @RequestParam(name = "category") String category) {
    if (pageNumber == null) pageNumber = 0;
    if (pageSize == null) pageSize = 5;
    return assetsService.sortAssets(companyId, category, pageNumber, pageSize);
  }

  @Operation(summary = "Check In Check Out Count Dto", description = "Endpoint to check in check out count dto")
  @GetMapping("checkInOutCount/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public CheckInCheckOutCountDTO checkInCheckOutCountDTO(@PathVariable Long companyId) {
    return assetsService.checkInCheckOut(companyId);
  }

  @Operation(summary = "Check In Out Asset", description = "Endpoint to check in out asset")
  @GetMapping("/checkInOutAsset/{companyId}/{checkedIn}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public List<AssetCheckInOut> checkInOutAsset(
          @PathVariable Long companyId, @PathVariable Boolean checkedIn) {
    return assetsService.filterByCheckedInOut(companyId, checkedIn);
  }

  @Operation(summary = "Get Check In Out Data", description = "Endpoint to get check in out data")
  @GetMapping("/checkInOutAssetData/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public PaginatedResultCheckInOutDTO<AssetCheckInOutData> getCheckInOutData(
          @PathVariable Long companyId,
          @RequestParam Long pageNumber,
          @RequestParam Long pageSize) {
    return assetsService.getAssetCheckInOutData(companyId, pageNumber, pageSize);
  }

  @Operation(summary = "Get Category List", description = "Endpoint to get category list")
  @GetMapping(value = "/getCategoryList/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public List<AssetCategory> getCategoryList(@PathVariable Long companyId) {
    return assetsService.getCategoryList(companyId);
  }



  @Operation(summary = "Get Category Active List", description = "Endpoint to get category active list")
  @GetMapping(value = "/getCategoryActiveList/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public List<AssetCategory> getCategoryActiveList(@PathVariable Long companyId) {
    return assetsService.getActiveCategoryList(companyId);
  }

  @Operation(summary = "Get Category By Id", description = "Endpoint to get category by id")
  @GetMapping(value = "/getCategoryListById/{companyId}/{id}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public AssetCategory getCategoryById(@PathVariable Long companyId, @PathVariable String id) {
    return assetsService.getCategoryListById(companyId, id);
  }

  @Operation(summary = "Count Asset By Category", description = "Endpoint to count asset by category")
  @GetMapping(value = "/countAssetByCategory/{category}")
  @PreAuthorize("@appSecurity.canViewAny(authentication, 'assets')")
  public int countAssetByCategory(@PathVariable String category) throws CategoryException {
    return assetsService.countAssetByCategory(category);
  }

  @Operation(summary = "Count Asset By Categories", description = "Endpoint to count asset by categories")
  @GetMapping(value = "/countAssetByCategories/{companyId}")
  @PreAuthorize("@appSecurity.canViewAny(authentication, 'assets')")
  public List<AssetCountByCategoryDTO> countAssetByCategories(@PathVariable Long companyId) throws CategoryException {
    return assetsService.countAssetByCategories(companyId);
  }

  @Operation(summary = "Get Active Assets", description = "Endpoint to get active assets")
  @GetMapping(value = "/getActiveAssets/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public List<AssetsDTO> getActiveAssets(@PathVariable Long companyId) {
    return assetsService.getActiveAssets(companyId);
  }

  @Operation(summary = "Get All Asset Inspection By Category", description = "Endpoint to get all asset inspection by category")
  @GetMapping(value = "/getAllAssetInspectionadvanceFilterByCategory/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'inspections')")
  public List<AssetCategoryInspection> getAllAssetInspectionByCategory(
          @PathVariable Long companyId, @RequestParam String category) throws Exception {
    return assetsService.getAllAssetInspectionByCategory(companyId, category);
  }

  @Operation(summary = "Get All Active Asset Inspection By Category", description = "Endpoint to get all asset inspection by category")
  @GetMapping(value = "/getAllActiveAssetInspectionByCategory/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'inspections')")
  public List<AssetCategoryInspection> getAllActiveAssetInspectionByCategory(
          @PathVariable Long companyId, @RequestParam String category) throws Exception {
    return assetsService.getAllActiveAssetInspectionByCategory(companyId, category);
  }

  @Operation(summary = "Get All Asset Inspection", description = "Endpoint to get all asset inspection")
  @GetMapping(value = "/getAllAssetInspection/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'inspections')")
  public List<AssetCategoryInspection> getAllAssetInspection(@PathVariable Long companyId) throws Exception {
    return assetsService.getAllAssetInspection(companyId);
  }

  @Operation(summary = "Get All Asset Inspection Instance", description = "Endpoint to get all asset inspection instance")
  @GetMapping(value = "/getAllAssetInspectionInstance/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'inspections')")
  public List<AssetCategoryInspectionInstance> getAllAssetInspectionInstance(@PathVariable Long companyId) {
    return assetsService.getAllAssetCategoryInspectionValues(companyId);
  }

  @Operation(summary = "Get All Asset Inspection Instance Paginated", description = "Endpoint to get all asset inspection instance paginated")
  @GetMapping(value = "/getAllAssetInspectionInstance/{companyId}/{pageNumber}/{pageSize}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'inspections')")
  public PaginatedResultDTO<AssetCategoryInspectionInstance> getAllAssetInspectionInstancePaginated(
          @PathVariable Long companyId,
          @PathVariable Integer pageNumber,
          @PathVariable Integer pageSize) {
    if (pageNumber == null) pageNumber = 0;
    if (pageSize == null) pageSize = 10;
    return assetsService.getAllAssetCategoryInspectionValuesPaginated(companyId, pageNumber, pageSize);
  }

  @Operation(summary = "Get All Asset Inspection Instance By Asset Id", description = "Endpoint to get all asset inspection instance by asset id")
  @GetMapping(value = "/getAllAssetInspectionInstanceByAssetId/{assetId}")
  @PreAuthorize("@appSecurity.canViewAny(authentication, 'inspections')")
  public List<AssetCategoryInspectionInstance> getAllAssetInspectionInstanceByAssetId(@PathVariable String assetId) {
    applyAssetCompanyTimeZone(assetId);
    return assetsService.getAllAssetCategoryInspectionInstanceByAsset(assetId);
  }

  @Operation(summary = "Get All Asset Inspection Instance By Asset Id Paginated", description = "Endpoint to get all asset inspection instance by asset id paginated")
  @GetMapping(value = "/getAllAssetInspectionInstanceByAssetId/{assetId}/{pageNumber}/{pageSize}")
  @PreAuthorize("@appSecurity.canViewAny(authentication, 'inspections')")
  public PaginatedResultDTO<AssetCategoryInspectionInstance> getAllAssetInspectionInstanceByAssetIdPaginated(
          @PathVariable String assetId,
          @PathVariable Integer pageNumber,
          @PathVariable Integer pageSize) {
    if (pageNumber == null) pageNumber = 0;
    if (pageSize == null) pageSize = 10;
    applyAssetCompanyTimeZone(assetId);
    log.info("Fetching paginated inspection instances for assetId: {}, pageNumber: {}, pageSize: {}", assetId, pageNumber, pageSize);
    return assetsService.getAllAssetCategoryInspectionInstanceByAssetPaginated(assetId, pageNumber, pageSize);
  }

  @Operation(summary = "Get Asset By Category", description = "Endpoint to get asset by category")
  @GetMapping(value = "/getAssetByCategory/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public Map<String, List<AssetsDTO>> getAssetByCategory(@PathVariable Long companyId) {
    return assetsService.getAssetByCategory(companyId);
  }

  @Operation(summary = "Get Location Bin Details", description = "Endpoint to get location bin details")
  @GetMapping(value = "/locationBinDetails/{companyId}/{name}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public String getLocationBinDetails(@PathVariable Long companyId, @PathVariable String name) {
    Optional<Bin> optBin = binRepository.findByCompanyIdAndBinNumberIgnoreCase(companyId, name);
    if (optBin.isPresent()) {
      Bin bin = optBin.get();
      Location location = getLocationForBin(bin);
      return location.getName().concat("->").concat(bin.getBinNumber());
    } else {
      return locationRepository.findByCompanyIdAndName(companyId, name)
              .map(Location::getName).orElse(null);
    }
  }

  @Operation(summary = "Get Asset Inspection", description = "Endpoint to get asset inspection")
  @GetMapping(value = "/getAssetInspection/{id}")
  @PreAuthorize("@appSecurity.canViewAny(authentication, 'inspections')")
  public AssetCategoryInspection getAssetInspection(@PathVariable String id) throws Exception {
    return assetsService.getAssetInspection(id);
  }

  @Operation(summary = "Get Unique Field Config", description = "Endpoint to get unique field config")
  @GetMapping("/uniqueFieldConfig/{companyId}")
//  @PreAuthorize("@appSecurity.canViewAny(authentication, #companyId, 'assets')")
  public ResponseEntity<List<AssetUniqueFieldConfigurationDTO>> getUniqueFieldConfig(@PathVariable Long companyId) throws Exception {

    return ResponseEntity.ok(assetsService.getUniqueFieldConfigurations(companyId));
  }

  @Operation(summary = "Advance Filter", description = "Endpoint to advance filter")
  @PostMapping("/advanceFilter/{pageNumber}/{pageSize}")
  @PreAuthorize("@appSecurity.canViewAny(authentication, 'assets')")
  public PaginatedResultDTO<String> advanceFilter(
          @RequestBody Object filter,
          @PathVariable(required = false) Integer pageNumber,
          @PathVariable(required = false) Integer pageSize,
          @RequestParam(name = "category", required = false) String category,
          @RequestParam(name = "search", required = false) String searchData,
          @RequestParam(name = "asc", required = false) Boolean asc) throws NoSubscriptionError {
    if (asc == null) asc = true;
    if (pageNumber == null) pageNumber = 0;
    if (pageSize == null) pageSize = 5;
    if (category == null || category.isEmpty()) { category = "updatedAt"; asc = false; }
    return assetsService.advanceFilter(filter, pageNumber, pageSize, category, searchData, asc);
  }

  @Operation(summary = "Get Assets With Advanced Filter", description = "Endpoint to get assets with advanced filter")
  @PostMapping("/advancedFilter/optimized")
  @PreAuthorize("@appSecurity.canView(authentication, #filter.companyId, 'assets')")
  public PaginatedAssetResponseDTO getAssetsWithAdvancedFilter(
          @RequestBody AssetAdvancedFilterDTO filter,
          @RequestParam(name = "search", required = false) String searchParam)
          throws NoSubscriptionError {
    log.info("Optimized advanced filter - CompanyId: {}", filter.getCompanyId());
    if (filter.getPageNumber() == null) filter.setPageNumber(0);
    if (filter.getPageSize() == null) filter.setPageSize(10);
    if (filter.getSortDirection() == null || filter.getSortDirection().isEmpty()) filter.setSortDirection("DESC");
    AdvanceFilterUtils.normalizeAssetAdvancedFilter(filter, searchParam);
    if (!AdvanceFilterUtils.normalizeSearch(filter.getSearch()).isEmpty()) {
      filter.setPageNumber(0);
    }
    return assetsService.getAssetsWithAdvancedFilter(filter);
  }

  // ─── Create / Write endpoints ─────────────────────────────────────────────

  @Operation(summary = "Add Assets", description = "Endpoint to add assets")
  @PutMapping("/addassets")
  @PreAuthorize("@appSecurity.canEdit(authentication, #assestsDTO.companyId, 'assets')")
  public void addAssets(@RequestBody AssetsDTO assestsDTO) throws Exception {
    Assets beforeState = null;
    Map<String, String> beforeExtras = Collections.emptyMap();
    if (assestsDTO.getId() != null) {
      Optional<Assets> existing = assetsRepository.findById(assestsDTO.getId());
      if (existing.isPresent()) {
        beforeState = existing.get();
        beforeExtras = toAssetExtraFieldsMap(beforeState.getId());
      }
    }

    AssetsDTO saved = assetsService.addAssets(assestsDTO);

    String resolvedMongoId = saved.getId() != null ? saved.getId() : assestsDTO.getId();
    Assets afterState = resolvedMongoId != null
            ? assetsRepository.findById(resolvedMongoId).orElse(null)
            : null;

    if (beforeState != null && afterState != null) {
      Map<String, Object> changes = AuditChangeCalculator.computeChanges(beforeState, afterState);
      Map<String, String> afterExtras = toAssetExtraFieldsMap(afterState.getId());
      changes.putAll(AuditChangeCalculator.computeExtraFieldValueChanges(beforeExtras, afterExtras));
      resolveLocationInChanges(changes);
      if (!changes.isEmpty()) {
        auditService.logUpdate(AuditModule.ASSET,
                String.valueOf(saved.getAssetId()), saved.getName(),
                saved.getCompanyId(), changes);
      }
    } else if (beforeState == null && afterState != null) {
      Map<String, Object> snapshot = new LinkedHashMap<>();
      snapshot.put("name", String.valueOf(afterState.getName()));
      snapshot.put("companyId", String.valueOf(afterState.getCompanyId()));
      toAssetExtraFieldsMap(afterState.getId()).forEach(snapshot::put);
      auditService.logCreate(AuditModule.ASSET, String.valueOf(saved.getAssetId()), saved.getName(),
              saved.getCompanyId(), snapshot);
    }
  }

  @Operation(summary = "Add New Assets", description = "Endpoint to add new assets")
  @PostMapping("/addNewAssets")
  @PreAuthorize("@appSecurity.canCreate(authentication, #assestsDTO.companyId, 'assets')")
  public ResponseEntity<AssetsDTO> addNewAssets(@RequestBody AssetsDTO assestsDTO) throws Exception {
    log.info("NEW ASSET DATA: {}", assestsDTO);
    AssetsDTO saved = assetsService.addAssets(assestsDTO);
    auditService.logCreate(AuditModule.ASSET, String.valueOf(saved.getAssetId()), saved.getName(),
            saved.getCompanyId(), Map.of("name", String.valueOf(saved.getName()),
                    "companyId", String.valueOf(saved.getCompanyId())));
    return ResponseEntity.ok(saved);
  }

  @Operation(summary = "Add Unique Field Config", description = "Endpoint to add unique field config")
  @PostMapping("/uniqueFieldConfig")
  @PreAuthorize("@appSecurity.canCreate(authentication, #assetUniqueFieldConfigurationDTO.companyId, 'assets')")
  public ResponseEntity<AssetUniqueFieldConfigurationDTO> addUniqueFieldConfig(@RequestBody AssetUniqueFieldConfigurationDTO assetUniqueFieldConfigurationDTO) throws Exception {

    log.info("Adding/Updating Unique Field Configuration: {}", assetUniqueFieldConfigurationDTO);
    AssetUniqueFieldConfiguration beforeState = assetUniqueFieldConfigurationRepository
            .findByCompanyIdAndFieldName(
                    assetUniqueFieldConfigurationDTO.getCompanyId(),
                    assetUniqueFieldConfigurationDTO.getFieldName())
            .orElse(null);

    AssetUniqueFieldConfigurationDTO result = assetsService.saveUniqueFieldConfiguration(assetUniqueFieldConfigurationDTO);

    AssetUniqueFieldConfiguration afterState = assetUniqueFieldConfigurationRepository
            .findByCompanyIdAndFieldName(
                    assetUniqueFieldConfigurationDTO.getCompanyId(),
                    assetUniqueFieldConfigurationDTO.getFieldName())
            .orElse(null);

    if (beforeState != null && afterState != null) {
      Map<String, Object> changes = AuditChangeCalculator.computeUniqueFieldChanges(beforeState, afterState);
      if (!changes.isEmpty()) {
        auditService.logUpdate(AuditModule.ASSET_CUSTOM_FIELD, afterState.getId(), afterState.getFieldName(),
                afterState.getCompanyId(), changes);
      }
    } else if (afterState != null) {
      auditService.logCreate(AuditModule.ASSET_CUSTOM_FIELD, afterState.getId(), afterState.getFieldName(),
              afterState.getCompanyId(),
              Map.of("fieldName", afterState.getFieldName(),
                      "isUnique", String.valueOf(afterState.getIsUnique()),
                      "type", afterState.getType() != null ? afterState.getType() : ""));
    }
    return ResponseEntity.ok(result);
  }

  @Operation(summary = "Import File", description = "Endpoint to import file")
  @PostMapping("/import/{companyId}/{email}")
  @PreAuthorize("@appSecurity.canCreate(authentication, #companyId, 'assets')")
  public void importFile(
          @RequestParam("file") MultipartFile file,
          @RequestParam("columnMappings") String columnMappings,
          @PathVariable Long companyId,
          @PathVariable String email)
          throws ImportFileRowException, MessagingException, ImportInProgressException,
          TrialImportNotAllowedException {

    trialService.validateImportAllowed(companyId);

    // ✅ STEP 1: Check if an import is already running for this company
    boolean isInProgress = importHistoryRepository
            .findTopByCompanyIdAndStatusAndRecordTypeOrderByDateDesc(companyId, "In-Progress", ImportHistoryRecordType.ADDASSET)
            .map(h -> h.getDate().isAfter(CompanyTimeZoneUtils.nowUtc().minusMinutes(30))) // stale-lock guard
            .orElse(false);

    if (isInProgress) {
      throw new ImportInProgressException(
              "An import is already in progress for this company. Please wait until it completes. You can check in the Import History for details."
      );
    }

    List<Location> locationList = locationRepository.findByCompanyId(companyId);
    List<Bin> binList = binRepository.findByCompanyId(companyId);
    List<AssetMandatoryFields> assetMandatoryList =
            assetMandatoryFieldsRepository.findByCompanyIdAndMandatory(companyId, true);
    List<String> mandatoryColumnList =
            assetMandatoryList.stream().map(ele -> ele.getName().toLowerCase()).toList();

    Map<String, String> columnMap = parseColumnMappings(columnMappings);

    long totalCount = countFileRows(file);
    if (totalCount > 1001) throw new ImportFileRowException("Import File cannot import more than 1000 rows");

    ImportHistory importHistoryDTO = new ImportHistory();
    importHistoryDTO.setFileName(file.getOriginalFilename());
    importHistoryDTO.setRecordType(ImportHistoryRecordType.ADDASSET);
    importHistoryDTO.setExecutedBy(email);
    importHistoryDTO.setDate(CompanyTimeZoneUtils.nowUtc());
    importHistoryDTO.setStatus("In-Progress");
    importHistoryDTO.setCompanyId(companyId);
    importHistoryDTO.setDate(CompanyTimeZoneUtils.nowUtc());
    importHistoryDTO.setComplete(0L);
    importHistoryDTO = customerService.addImportHistory(importHistoryDTO);

    try (CSVReader csvReader = new CSVReader(new InputStreamReader(file.getInputStream()))) {
      String[] headers = csvReader.readNext();
      Map<Integer, String> headerMap = buildHeaderMap(headers);

      Workbook workbook = new XSSFWorkbook();
      Sheet errorSheet = workbook.createSheet("Errors");
      CellStyle errorCellStyle = createErrorCellStyle(workbook);
      int excelIndex = 0;

      Row headerRow = errorSheet.createRow(excelIndex++);
      for (int i = 0; i < headers.length; i++) headerRow.createCell(i).setCellValue(headers[i]);
      headerRow.createCell(headers.length).setCellValue("Error");

      long currCount = 0;

      String[] row;
      while ((row = csvReader.readNext()) != null) {
        if (isEmptyRow(row)) continue;

        AssetsDTO assetsDTO = new AssetsDTO();
        assetsDTO.setCompanyId(companyId);
        int errorFlag = 0;
        StringBuilder errorDesc = new StringBuilder();
        Map<Integer, Boolean> errorCellMap = new HashMap<>();

        for (int j = 0; j < row.length; j++) {
          String field = headerMap.get(j);
          log.info("Column Mapping for field '{}': '{}'", field, columnMap.get(field));
          if (columnMap.get(field) == null) continue;

          label:
          switch (columnMap.get(field).toLowerCase()) {
            case "name":
              log.info("NAME FIELD VALUE: '{}'", row[j]);
              if (row[j].trim().isEmpty()) {
                appendAssetImportError(errorDesc, "ERROR WITH NO NAME WHILE ADDING IN ASSET");
                errorFlag = 1;
                errorCellMap.put(j, true);
              } else {
                assetsDTO.setName(row[j]);
              }
              break;
            case "serial number":
              if (mandatoryColumnList.contains("serialnumber") && row[j].trim().isEmpty()) {
                appendAssetImportError(errorDesc, "ERROR WITH SERIAL NUMBER MANDATORY WHILE ADDING IN ASSET");
                errorFlag = 1;
                errorCellMap.put(j, true);
              } else { assetsDTO.setSerialNumber(row[j]); }
              break;
            case "category":
              if (mandatoryColumnList.contains("category") && row[j].trim().isEmpty()) {
                appendAssetImportError(errorDesc, "ERROR WITH CATEGORY MANDATORY WHILE ADDING IN ASSET");
                errorFlag = 1;
                errorCellMap.put(j, true);
                break;
              }
              final String categoryValue = row[j].trim();
              if (!categoryValue.isBlank()) {
                List<AssetCategory> match = assetCategoryRepository.findByCompanyId(companyId)
                        .stream().filter(x -> x.getName().equalsIgnoreCase(categoryValue))
                        .toList();
                if (match.isEmpty()) {
                  appendAssetImportError(errorDesc, "ERROR WHILE ADDING IN CATEGORY");
                  errorFlag = 1;
                  errorCellMap.put(j, true);
                } else assetsDTO.setCategory(match.get(0).getName());
              }
              break;
            case "customer":
              if (mandatoryColumnList.contains("customer") && row[j].trim().isEmpty()) {
                appendAssetImportError(errorDesc, "ERROR WITH CUSTOMER MANDATORY WHILE ADDING IN ASSET");
                errorFlag = 1;
                errorCellMap.put(j, true);
                break;
              }
              String customerName = row[j].trim();
              if (!customerName.isBlank()) {
                CompanyCustomerDTO customerDTO = companyCustomerAPI.getCompanyCustomerByLocalId(customerName, companyId);
                if (customerDTO == null) {
                  appendAssetImportError(errorDesc, "ERROR WHILE ADDING IN CUSTOMER");
                  errorFlag = 1;
                  errorCellMap.put(j, true);
                } else {
                  assetsDTO.setCustomerId(customerDTO.getId());
                  assetsDTO.setCustomer(customerDTO.getName());
                }
              }
              break;
            case "location":
              if (mandatoryColumnList.contains("location") && row[j].trim().isEmpty()) {
                appendAssetImportError(errorDesc, "ERROR WITH LOCATION MANDATORY WHILE ADDING IN ASSET");
                errorFlag = 1;
                errorCellMap.put(j, true);
                break;
              }
              else if (row[j].trim().isEmpty()) { break; }
              String loc = row[j].trim();
              if(!loc.isEmpty()){
                String code= loc.substring(0, Math.min(loc.length(), 3)).toLowerCase();
                Long id;
                try{
                id=loc.length() > 3 ? Long.parseLong(loc.substring(3)) : null;
                }
                catch (NumberFormatException e){
                  appendAssetImportError(errorDesc, "ERROR WHILE ADDING IN LOCATION");
                  errorFlag = 1;
                  errorCellMap.put(j, true);
                  break;
                }
                if(code.equals("bin")){
                  List<Bin> bins = binList.stream()
                          .filter(b -> b.getBinId().equals(id)).toList();
                  if (!bins.isEmpty()) { assetsDTO.setLocation("bin:" + bins.get(0).getId()); break; }
                  appendAssetImportError(errorDesc, "ERROR WHILE ADDING IN LOCATION");
                  errorFlag = 1;
                  errorCellMap.put(j, true);
                }
                else if(code.equals("loc")){
                  List<Location> locs = locationList.stream()
                          .filter(l -> l.getLocationId().equals(id)).toList();
                  if (!locs.isEmpty()) { assetsDTO.setLocation("location:" + locs.get(0).getId()); break; }
                  appendAssetImportError(errorDesc, "ERROR WHILE ADDING IN LOCATION");
                  errorFlag = 1;
                  errorCellMap.put(j, true);
                }else{
                  appendAssetImportError(errorDesc, "ERROR WHILE ADDING IN LOCATION");
                  errorFlag = 1;
                  errorCellMap.put(j, true);
                }



              }

              break;
            case "status":
              switch (row[j].toLowerCase()) {
                case "active": assetsDTO.setStatus("active"); break label;
                case "inactive": assetsDTO.setStatus("inactive"); break label;
                case "outofservice": assetsDTO.setStatus("outofservice"); break label;
                default: assetsDTO.setStatus("active"); break label;
              }
          }
        }

        log.info("Error Flag : {}", errorFlag);
        log.info("Asset DTO : {}", assetsDTO.toString());

        List<AssetExtraFieldName> extraFieldNames = extraFieldNameRepository.findByCompanyId(companyId);
        Map<String, String> extraFieldValues = new HashMap<>();
        Map<String, String> extraFieldDisplayNames = new HashMap<>();
        List<String> formatErrorMessages = new ArrayList<>();

        for (int j = 0; j < row.length; j++) {
          String field = headerMap.get(j);
          String value = row[j] != null ? row[j].trim() : "";

          if (columnMap.get(field) == null) continue;

          for (AssetExtraFieldName extraFieldName : extraFieldNames) {
            if (columnMap.get(field).equalsIgnoreCase(extraFieldName.getName())) {
              String formattedValue = value;
              boolean fieldValid = true;

              if (mandatoryColumnList.contains(extraFieldName.getName().toLowerCase())
                      && value.trim().isEmpty()) {
                formatErrorMessages.add("ERROR WITH " + extraFieldName.getName().toUpperCase()
                        + " MANDATORY WHILE ADDING IN ASSET");
                errorCellMap.put(j, true);
                errorFlag = 1;
                fieldValid = false;
              }
              else if ("number".equals(extraFieldName.getType()) && !value.trim().isEmpty()) {
                try {
                  int val = Integer.parseInt(value);
                  formattedValue = Integer.toString(val);
                } catch (NumberFormatException e) {
                  formatErrorMessages.add("ERROR WHILE ADDING IN "
                          + extraFieldName.getName().toUpperCase());
                  errorCellMap.put(j, true);
                  errorFlag = 1;
                  fieldValid = false;
                }
              }
              else if ("date".equals(extraFieldName.getType()) && !value.trim().isEmpty()) {
                try {
                  DateTimeFormatter inputFormatter = DateTimeFormatter.ofPattern("dd-MM-yyyy");
                  LocalDate date = LocalDate.parse(value, inputFormatter);
                  DateTimeFormatter outputFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");
                  formattedValue = date.format(outputFormatter);
                } catch (Exception e) {
                  formatErrorMessages.add("ERROR WHILE ADDING IN "
                          + extraFieldName.getName().toUpperCase());
                  errorCellMap.put(j, true);
                  errorFlag = 1;
                  fieldValid = false;
                }
              }

              if (fieldValid) {
                extraFieldValues.put(extraFieldName.getName().toLowerCase(), formattedValue);
                extraFieldDisplayNames.put(extraFieldName.getName().toLowerCase(), extraFieldName.getName());
              }
              break;
            }
          }
        }

        if (!validateAllUniqueFieldsForImport(assetsDTO, extraFieldValues, companyId, errorDesc,
                errorCellMap, headerMap, columnMap)) {
          errorFlag = 1;
          log.warn("Unique field validation failed: {}", errorDesc.toString());
        }

        if (!formatErrorMessages.isEmpty()) {
          for (String formatErrorMessage : formatErrorMessages) {
            appendAssetImportError(errorDesc, formatErrorMessage);
          }
        }

        if (errorFlag == 0) {
          log.info("Attempting to save asset: {}", assetsDTO.toString());
          AssetsDTO savedAssetDTO = assetsService.addAssets(assetsDTO);

          for (Map.Entry<String, String> entry : extraFieldValues.entrySet()) {
            String lowerKey = entry.getKey();
            String originalName = extraFieldDisplayNames.getOrDefault(lowerKey, entry.getKey());

            Optional<AssetExtraFields> existingExtra =
                    extraFieldsRepository.findByNameAndAssetId(originalName, savedAssetDTO.getId());
            AssetExtraFields extraFields = existingExtra.orElse(new AssetExtraFields());

            extraFields.setAssetId(savedAssetDTO.getId());
            extraFields.setName(originalName);
            extraFields.setValue(entry.getValue());
            extraFields.setCompanyId(companyId);

            for (AssetExtraFieldName extraFieldName : extraFieldNames) {
              if (extraFieldName.getName().equalsIgnoreCase(originalName)) {
                extraFields.setType(extraFieldName.getType());
                break;
              }
            }

            extraFieldsRepository.save(extraFields);
            log.info("Extra field saved: {} = {}", originalName, entry.getValue());
          }
        }

        if (errorFlag != 0) {
          Row errorRow = errorSheet.createRow(excelIndex++);
          for (int k = 0; k < row.length; k++) {
            Cell cell = errorRow.createCell(k);
            cell.setCellValue(row[k]);
          }
          for (Map.Entry<Integer, Boolean> entry : errorCellMap.entrySet()) {
            if (entry.getValue()) {
              Cell errorCell = errorRow.getCell(entry.getKey());
              if (errorCell != null) errorCell.setCellStyle(errorCellStyle);
            }
          }
          Cell errorDescriptionCell = errorRow.createCell(row.length);
          errorDescriptionCell.setCellValue(errorDesc.toString());
          errorDescriptionCell.setCellStyle(errorCellStyle);
          log.warn("Import error recorded at row {}: {}", excelIndex - 1, errorDesc.toString());
        }

        currCount++;
        importHistoryDTO.setDate(CompanyTimeZoneUtils.nowUtc());
        importHistoryDTO.setComplete((currCount * 100L) / (totalCount - 1));
        importHistoryDTO = customerService.addImportHistory(importHistoryDTO);
      }

      if (excelIndex > 1) {
        importHistoryDTO.setHasErrorReport(true);
        importHistoryDTO.setErrorReportFileName("AssetImportErrors.xlsx");
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
          workbook.write(baos);
          importHistoryDTO.setErrorReportFile(baos.toByteArray());
        }
      }

      sendImportEmail(email, workbook, excelIndex > 1, "Asset Import Results - AssetYug");
      importHistoryDTO.setStatus("Completed");
      importHistoryDTO.setMessage(excelIndex > 1 ? "We have sent import result via email" : "Import was Successfully Done");

    } catch (IOException | CsvValidationException e) {
      importHistoryDTO.setStatus("Failed");
      importHistoryDTO.setMessage(e.getMessage());
      log.error("Import failed", e);
    } catch (Exception e) {
      throw new RuntimeException(e);
    }

    customerService.addImportHistory(importHistoryDTO);
    sendImportNotification(companyId, file.getOriginalFilename());
    log.info("Import completed for companyId: {}", companyId);
  }

  @Operation(summary = "Update Asset With File", description = "Endpoint to update asset with file")
  @PostMapping("/importUpdation/{companyId}/{email}")
  @PreAuthorize("@appSecurity.canEdit(authentication, #companyId, 'assets')")
  public void updateAssetWithFile(
          @RequestParam("file") MultipartFile file,
          @RequestParam("columnMappings") String columnMappings,
          @PathVariable Long companyId,
          @PathVariable String email)
          throws CsvValidationException, JsonParseException, IOException,
          MessagingException, ImportFileRowException, NoSubscriptionError, ImportInProgressException,
          TrialImportNotAllowedException {

    trialService.validateImportAllowed(companyId);

    boolean isInProgress = importHistoryRepository
            .findTopByCompanyIdAndStatusAndRecordTypeOrderByDateDesc(companyId, "In-Progress", ImportHistoryRecordType.UPDATEASSET)
            .map(h -> h.getDate().isAfter(CompanyTimeZoneUtils.nowUtc().minusMinutes(30)))
            .orElse(false);

    if (isInProgress) {
      throw new ImportInProgressException(
              "An import is already in progress for this company. Please wait until it completes. You can check in the Import History for details."
      );
    }

    List<Location> locationList = locationRepository.findByCompanyId(companyId);
    List<Bin> binList = binRepository.findByCompanyId(companyId);
    List<AssetMandatoryFields> assetMandatoryList =
            assetMandatoryFieldsRepository.findByCompanyIdAndMandatory(companyId, true);
    List<String> mandatoryColumnList =
            assetMandatoryList.stream().map(ele -> ele.getName().toLowerCase()).toList();

    Map<String, String> columnMap = parseColumnMappings(columnMappings);

    long totalCount = countFileRows(file);
    if (totalCount > 1001) throw new ImportFileRowException("Import File cannot import more than 1000 rows");

    ImportHistory importHistoryDTO = new ImportHistory();
    importHistoryDTO.setFileName(file.getOriginalFilename());
    importHistoryDTO.setRecordType(ImportHistoryRecordType.UPDATEASSET);
    importHistoryDTO.setExecutedBy(email);
    importHistoryDTO.setDate(CompanyTimeZoneUtils.nowUtc());
    importHistoryDTO.setStatus("In-Progress");
    importHistoryDTO.setCompanyId(companyId);
    importHistoryDTO.setDate(CompanyTimeZoneUtils.nowUtc());
    importHistoryDTO.setComplete(0L);
    importHistoryDTO = customerService.addImportHistory(importHistoryDTO);

    try (CSVReader csvReader = new CSVReader(new InputStreamReader(file.getInputStream()))) {
      String[] headers = csvReader.readNext();
      Map<Integer, String> headerMap = buildHeaderMap(headers);

      Workbook workbook = new XSSFWorkbook();
      Sheet errorSheet = workbook.createSheet("Errors");
      CellStyle errorCellStyle = createErrorCellStyle(workbook);
      int excelIndex = 0;

      Row headerRow = errorSheet.createRow(excelIndex++);
      for (int i = 0; i < headers.length; i++) headerRow.createCell(i).setCellValue(headers[i]);
      headerRow.createCell(headers.length).setCellValue("Error");

      long currCount = 0;
      String[] row;
      while ((row = csvReader.readNext()) != null) {
        if (isEmptyRow(row)) continue;

        int errorFlag = 0;
        StringBuilder errorDesc = new StringBuilder();
        Map<Integer, Boolean> errorCellMap = new HashMap<>();
        AssetsDTO assetsDTO = null;
        String excludeAssetId = null;

        int assetIdCellIndex = -1;
        String assetIdValue = null;
        for (int j = 0; j < row.length; j++) {
          String field = headerMap.get(j);
          if (columnMap.get(field) != null && "assetid".equalsIgnoreCase(columnMap.get(field))) {
            assetIdCellIndex = j;
            assetIdValue = row[j] != null ? row[j].trim() : "";
            break;
          }
        }

        if (assetIdValue == null || assetIdValue.isEmpty()) {
          appendAssetImportError(errorDesc, "ERROR WITH NO ASSET ID WHILE UPDATING IN ASSET");
          errorFlag = 1;
          if (assetIdCellIndex >= 0) errorCellMap.put(assetIdCellIndex, true);
        } else {
          try {
            Optional<Assets> myAssets = assetsRepository.findByAssetIdAndCompanyId(
                    Integer.parseInt(assetIdValue), companyId);
            if (myAssets.isEmpty()) {
              appendAssetImportError(errorDesc, "ERROR ASSET ID NOT FOUND WHILE UPDATING IN ASSET");
              errorFlag = 1;
              if (assetIdCellIndex >= 0) errorCellMap.put(assetIdCellIndex, true);
            } else {
              assetsDTO = modelMapper.map(myAssets.get(), AssetsDTO.class);
              excludeAssetId = assetsDTO.getId();
            }
          } catch (NumberFormatException e) {
            appendAssetImportError(errorDesc, "ERROR WITH INVALID ASSET ID WHILE UPDATING IN ASSET");
            errorFlag = 1;
            if (assetIdCellIndex >= 0) errorCellMap.put(assetIdCellIndex, true);
          }
        }

        if (assetsDTO == null) {
          assetsDTO = new AssetsDTO();
          assetsDTO.setCompanyId(companyId);
        }

        for (int j = 0; j < row.length; j++) {
          String field = headerMap.get(j);
          if (columnMap.get(field) == null) continue;

          String mappedField = columnMap.get(field).toLowerCase();
          if ("assetid".equals(mappedField)) continue;

          label:
          switch (mappedField) {
            case "name":
              if (row[j].trim().isEmpty()) {
                appendAssetImportError(errorDesc, "ERROR WITH NO NAME WHILE UPDATING IN ASSET");
                errorFlag = 1;
                errorCellMap.put(j, true);
              } else {
                assetsDTO.setName(row[j]);
              }
              break;
            case "serial number":
            case "serialnumber":
              if (mandatoryColumnList.contains("serialnumber") && row[j].trim().isEmpty()) {
                appendAssetImportError(errorDesc, "ERROR WITH SERIAL NUMBER MANDATORY WHILE UPDATING IN ASSET");
                errorFlag = 1;
                errorCellMap.put(j, true);
              } else {
                assetsDTO.setSerialNumber(row[j]);
              }
              break;
            case "category":
              if (mandatoryColumnList.contains("category") && row[j].trim().isEmpty()) {
                appendAssetImportError(errorDesc, "ERROR WITH CATEGORY MANDATORY WHILE UPDATING IN ASSET");
                errorFlag = 1;
                errorCellMap.put(j, true);
                break;
              }
              final String categoryValue = row[j].trim();
              if (!categoryValue.isBlank()) {
                List<AssetCategory> match = assetCategoryRepository.findByCompanyId(companyId)
                        .stream().filter(x -> x.getName().equalsIgnoreCase(categoryValue))
                        .toList();
                if (match.isEmpty()) {
                  appendAssetImportError(errorDesc, "ERROR WHILE UPDATING IN CATEGORY");
                  errorFlag = 1;
                  errorCellMap.put(j, true);
                } else {
                  assetsDTO.setCategory(match.get(0).getName());
                }
              }
              break;
            case "customer":
              if (mandatoryColumnList.contains("customer") && row[j].trim().isEmpty()) {
                appendAssetImportError(errorDesc, "ERROR WITH CUSTOMER MANDATORY WHILE UPDATING IN ASSET");
                errorFlag = 1;
                errorCellMap.put(j, true);
                break;
              }
              String customerName = row[j].trim();
              if (!customerName.isBlank()) {
                CompanyCustomerDTO customerDTO = companyCustomerAPI.getCompanyCustomerByLocalId(customerName, companyId);
                if (customerDTO == null) {
                  appendAssetImportError(errorDesc, "ERROR WHILE UPDATING IN CUSTOMER");
                  errorFlag = 1;
                  errorCellMap.put(j, true);
                } else {
                  assetsDTO.setCustomerId(customerDTO.getId());
                  assetsDTO.setCustomer(customerDTO.getName());
                }
              }
              break;
            case "location":
              if (mandatoryColumnList.contains("location") && row[j].trim().isEmpty()) {
                appendAssetImportError(errorDesc, "ERROR WITH LOCATION MANDATORY WHILE UPDATING IN ASSET");
                errorFlag = 1;
                errorCellMap.put(j, true);
                break;
              } else if (row[j].trim().isEmpty()) {
                break;
              }
              String loc = row[j].trim();
              if (!loc.isEmpty()) {
                String code = loc.substring(0, Math.min(loc.length(), 3)).toLowerCase();
                Long id;
                try {
                  id = loc.length() > 3 ? Long.parseLong(loc.substring(3)) : null;
                } catch (NumberFormatException e) {
                  appendAssetImportError(errorDesc, "ERROR WHILE UPDATING IN LOCATION");
                  errorFlag = 1;
                  errorCellMap.put(j, true);
                  break;
                }
                if (code.equals("bin")) {
                  List<Bin> bins = binList.stream()
                          .filter(b -> b.getBinId().equals(id)).toList();
                  if (!bins.isEmpty()) {
                    assetsDTO.setLocation("bin:" + bins.get(0).getId());
                    break;
                  }
                  appendAssetImportError(errorDesc, "ERROR WHILE UPDATING IN LOCATION");
                  errorFlag = 1;
                  errorCellMap.put(j, true);
                } else if (code.equals("loc")) {
                  List<Location> locs = locationList.stream()
                          .filter(l -> l.getLocationId().equals(id)).toList();
                  if (!locs.isEmpty()) {
                    assetsDTO.setLocation("location:" + locs.get(0).getId());
                    break;
                  }
                  appendAssetImportError(errorDesc, "ERROR WHILE UPDATING IN LOCATION");
                  errorFlag = 1;
                  errorCellMap.put(j, true);
                } else {
                  appendAssetImportError(errorDesc, "ERROR WHILE UPDATING IN LOCATION");
                  errorFlag = 1;
                  errorCellMap.put(j, true);
                }
              }
              break;
            case "status":
              switch (row[j].toLowerCase()) {
                case "active": assetsDTO.setStatus("active"); break label;
                case "inactive": assetsDTO.setStatus("inactive"); break label;
                case "outofservice": assetsDTO.setStatus("outofservice"); break label;
                default: assetsDTO.setStatus("active"); break label;
              }
          }
        }

        List<AssetExtraFieldName> extraFieldNames = extraFieldNameRepository.findByCompanyId(companyId);
        Map<String, String> extraFieldValues = new HashMap<>();
        Map<String, String> extraFieldDisplayNames = new HashMap<>();
        List<String> formatErrorMessages = new ArrayList<>();

        for (int j = 0; j < row.length; j++) {
          String field = headerMap.get(j);
          String value = row[j] != null ? row[j].trim() : "";

          if (columnMap.get(field) == null) continue;

          for (AssetExtraFieldName extraFieldName : extraFieldNames) {
            if (columnMap.get(field).equalsIgnoreCase(extraFieldName.getName())) {
              String formattedValue = value;
              boolean fieldValid = true;

              if (mandatoryColumnList.contains(extraFieldName.getName().toLowerCase())
                      && value.trim().isEmpty()) {
                formatErrorMessages.add("ERROR WITH " + extraFieldName.getName().toUpperCase()
                        + " MANDATORY WHILE UPDATING IN ASSET");
                errorCellMap.put(j, true);
                errorFlag = 1;
                fieldValid = false;
              } else if ("number".equals(extraFieldName.getType()) && !value.trim().isEmpty()) {
                try {
                  int val = Integer.parseInt(value);
                  formattedValue = Integer.toString(val);
                } catch (NumberFormatException e) {
                  formatErrorMessages.add("ERROR WHILE UPDATING IN "
                          + extraFieldName.getName().toUpperCase());
                  errorCellMap.put(j, true);
                  errorFlag = 1;
                  fieldValid = false;
                }
              } else if ("date".equals(extraFieldName.getType()) && !value.trim().isEmpty()) {
                try {
                  DateTimeFormatter inputFormatter = DateTimeFormatter.ofPattern("dd-MM-yyyy");
                  LocalDate date = LocalDate.parse(value, inputFormatter);
                  DateTimeFormatter outputFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");
                  formattedValue = date.format(outputFormatter);
                } catch (Exception e) {
                  formatErrorMessages.add("ERROR WHILE UPDATING IN "
                          + extraFieldName.getName().toUpperCase());
                  errorCellMap.put(j, true);
                  errorFlag = 1;
                  fieldValid = false;
                }
              }

              if (fieldValid) {
                extraFieldValues.put(extraFieldName.getName().toLowerCase(), formattedValue);
                extraFieldDisplayNames.put(extraFieldName.getName().toLowerCase(), extraFieldName.getName());
              }
              break;
            }
          }
        }

        if (excludeAssetId != null
                && !validateAllUniqueFieldsForImport(assetsDTO, extraFieldValues, companyId, errorDesc,
                errorCellMap, headerMap, columnMap, excludeAssetId, "UPDATING")) {
          errorFlag = 1;
          log.warn("Unique field validation failed during update: {}", errorDesc.toString());
        }

        if (!formatErrorMessages.isEmpty()) {
          for (String formatErrorMessage : formatErrorMessages) {
            appendAssetImportError(errorDesc, formatErrorMessage);
          }
        }

        if (errorFlag == 0 && excludeAssetId != null) {
          log.info("Attempting to update asset: {}", assetsDTO.toString());
          AssetsDTO updatedAssetDTO = assetsService.addAssets(assetsDTO);

          for (Map.Entry<String, String> entry : extraFieldValues.entrySet()) {
            String lowerKey = entry.getKey();
            String originalName = extraFieldDisplayNames.getOrDefault(lowerKey, entry.getKey());

            Optional<AssetExtraFields> existingExtra =
                    extraFieldsRepository.findByNameAndAssetId(originalName, updatedAssetDTO.getId());
            AssetExtraFields extraFields = existingExtra.orElse(new AssetExtraFields());

            extraFields.setAssetId(updatedAssetDTO.getId());
            extraFields.setName(originalName);
            extraFields.setValue(entry.getValue());
            extraFields.setCompanyId(companyId);

            for (AssetExtraFieldName extraFieldName : extraFieldNames) {
              if (extraFieldName.getName().equalsIgnoreCase(originalName)) {
                extraFields.setType(extraFieldName.getType());
                break;
              }
            }

            extraFieldsRepository.save(extraFields);
            log.info("Extra field updated: {} = {}", originalName, entry.getValue());
          }
        }

        if (errorFlag != 0) {
          Row errorRow = errorSheet.createRow(excelIndex++);
          for (int k = 0; k < row.length; k++) {
            Cell cell = errorRow.createCell(k);
            cell.setCellValue(row[k]);
          }
          for (Map.Entry<Integer, Boolean> entry : errorCellMap.entrySet()) {
            if (entry.getValue()) {
              Cell errorCell = errorRow.getCell(entry.getKey());
              if (errorCell != null) errorCell.setCellStyle(errorCellStyle);
            }
          }
          Cell errorDescriptionCell = errorRow.createCell(row.length);
          errorDescriptionCell.setCellValue(errorDesc.toString());
          errorDescriptionCell.setCellStyle(errorCellStyle);
          log.warn("Update import error recorded at row {}: {}", excelIndex - 1, errorDesc.toString());
        }

        currCount++;
        importHistoryDTO.setDate(CompanyTimeZoneUtils.nowUtc());
        importHistoryDTO.setComplete((currCount * 100L) / (totalCount - 1));
        importHistoryDTO = customerService.addImportHistory(importHistoryDTO);
      }

      if (excelIndex > 1) {
        importHistoryDTO.setHasErrorReport(true);
        importHistoryDTO.setErrorReportFileName("AssetUpdateImportErrors.xlsx");
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
          workbook.write(baos);
          importHistoryDTO.setErrorReportFile(baos.toByteArray());
        }
      }

      sendImportEmail(email, workbook, excelIndex > 1, "Asset Update Results - AssetYug");
      importHistoryDTO.setStatus("Completed");
      importHistoryDTO.setMessage(excelIndex > 1 ? "We have sent import result via email" : "Import was Successfully Done");

    } catch (IOException | CsvValidationException e) {
      importHistoryDTO.setStatus("Failed");
      importHistoryDTO.setMessage(e.getMessage());
      log.error("Update import failed", e);
    } catch (Exception e) {
      throw new RuntimeException(e);
    }

    customerService.addImportHistory(importHistoryDTO);
    sendImportNotification(companyId, file.getOriginalFilename());
    log.info("Update import completed for companyId: {}", companyId);
  }

  @Operation(summary = "Upload Image", description = "Endpoint to upload image")
  @PostMapping("/imageUpload")
  @PreAuthorize("@appSecurity.canCreateAny(authentication, 'assets')")
  public void uploadImage(@RequestBody AssetImageDTO assetImageDTO) throws Exception {
    assetsService.addImage(assetImageDTO);
  }

  @Operation(summary = "Remove Image", description = "Endpoint to remove image")
  @PostMapping("/removeImage")
  @PreAuthorize("@appSecurity.canCreateAny(authentication, 'assets')")
  public void removeImage(@RequestBody String id) throws Exception {
    assetsService.removeImage(id);
  }

  @Operation(summary = "Add New Fields", description = "Endpoint to add new fields")
  @PostMapping("/addfields")
  @PreAuthorize("@appSecurity.canCreateAny(authentication, 'assets')")
  public void addNewFields(@RequestBody AssetExtraFieldsDTO extraFieldsDTO) throws Exception {
    String oldValue = resolveAssetExtraFieldOldValue(extraFieldsDTO);
    assetsService.addExtraFields(extraFieldsDTO);
    auditAssetExtraFieldValueChange(extraFieldsDTO, oldValue);
  }

  @Operation(summary = "Add Extra Field Name", description = "Endpoint to add extra field name")
  @PostMapping("/addExtraFieldName")
  @PreAuthorize("@appSecurity.canCreate(authentication, #extraFieldNameDTO.companyId, 'assets')")
  public void addExtraFieldName(@RequestBody AssetExtraFieldNameDTO extraFieldNameDTO) throws Exception {
    assetsService.addAssetExtraField(extraFieldNameDTO);
    auditService.logCreate(AuditModule.ASSET_CUSTOM_FIELD, extraFieldNameDTO.getId(),
            extraFieldNameDTO.getName(), extraFieldNameDTO.getCompanyId(),
            Map.of("name", String.valueOf(extraFieldNameDTO.getName()),
                    "type", String.valueOf(extraFieldNameDTO.getType())));
  }

  @Operation(summary = "Add Check In Out", description = "Endpoint to add check in out")
  @PostMapping("/addCheckInOut")
  @PreAuthorize("@appSecurity.canCreate(authentication, #checkInDTO.companyId, 'assets')")
  public void addCheckInOut(@RequestBody AssetCheckInDTO checkInDTO) throws NoSubscriptionError {
    assetsService.addCheckInOut(checkInDTO);
    auditService.log(AuditModule.ASSET_CHECK_IN_OUT, AuditAction.CREATE,
            checkInDTO.getAssetId(), checkInDTO.getAssetId(), checkInDTO.getCompanyId(),
            "Asset check-in/out recorded", Map.of("assetId", String.valueOf(checkInDTO.getAssetId())));
  }

  @Operation(summary = "Add Asset File", description = "Endpoint to add asset file")
  @PostMapping("/addFile/{assetId}/{username}")
  @PreAuthorize("@appSecurity.canCreateAny(authentication, 'assets')")
  public ResponseEntity<ResponseMessageDTO> addAssetFile(
          @RequestParam("file") MultipartFile file,
          @PathVariable String assetId,
          @PathVariable String username) throws NoSubscriptionError {
    if (assetsRepository.findById(assetId).isEmpty()) {
      ResponseMessageDTO r = new ResponseMessageDTO();
      r.setResponseMessage("Asset not found");
      return new ResponseEntity<>(r, HttpStatus.NOT_FOUND);
    }
    try {
      AssetFile savedFile = assetsService.addAssetFile(file, assetId, username);
      Assets asset = assetsRepository.findById(assetId).orElseThrow();
      String fileName = file.getOriginalFilename();
      auditService.logUpdate(AuditModule.ASSET,
              String.valueOf(asset.getAssetId()), asset.getName(), asset.getCompanyId(),
              "Uploaded file: " + fileName,
              AuditChangeCalculator.fileUploadedChanges(fileName, savedFile.getId()));
      ResponseMessageDTO r = new ResponseMessageDTO();
      r.setResponseMessage("Uploaded successfully: " + file.getOriginalFilename());
      return new ResponseEntity<>(r, HttpStatus.OK);
    } catch (IOException e) {
      ResponseMessageDTO r = new ResponseMessageDTO();
      r.setResponseMessage("Could not upload: " + file.getOriginalFilename());
      return new ResponseEntity<>(r, HttpStatus.INTERNAL_SERVER_ERROR);
    }
  }

  @Operation(summary = "Mandatory Fields", description = "Endpoint to mandatory fields")
  @PostMapping("/mandatoryFields")
  @PreAuthorize("@appSecurity.canEdit(authentication, #mandatoryFields.companyId, 'assets')")
  public void mandatoryFields(@RequestBody AssetMandatoryFields mandatoryFields) throws NoSubscriptionError {
    AssetMandatoryFields beforeState = assetMandatoryFieldsRepository
            .findByNameAndCompanyId(mandatoryFields.getName(), mandatoryFields.getCompanyId())
            .orElse(null);

    assetsService.updateMandatoryFields(mandatoryFields);

    AssetMandatoryFields afterState = assetMandatoryFieldsRepository
            .findByNameAndCompanyId(mandatoryFields.getName(), mandatoryFields.getCompanyId())
            .orElse(mandatoryFields);

    if (beforeState != null) {
      Map<String, Object> changes = AuditChangeCalculator.computeMandatoryShowChanges(beforeState, afterState, "mandatory");
      if (!changes.isEmpty()) {
        auditService.logUpdate(AuditModule.ASSET_CUSTOM_FIELD, afterState.getId(), afterState.getName(),
                afterState.getCompanyId(), changes);
      }
    } else {
      auditService.logCreate(AuditModule.ASSET_CUSTOM_FIELD, afterState.getId(), afterState.getName(),
              afterState.getCompanyId(),
              Map.of("name", afterState.getName(), "mandatory", String.valueOf(afterState.isMandatory())));
    }
  }

  @Operation(summary = "Show Fields", description = "Endpoint to show fields")
  @PostMapping("/showFields")
  @PreAuthorize("@appSecurity.canEdit(authentication, #showFields.companyId, 'assets')")
  public void showFields(@RequestBody AssetShowFields showFields) throws NoSubscriptionError {
    log.info("Show Fields Request: {}", showFields.toString());
    AssetShowFields beforeState = assetShowFieldsRepository
            .findByNameAndCompanyId(showFields.getName(), showFields.getCompanyId())
            .orElse(null);

    assetsService.updateShowFields(showFields);

    AssetShowFields afterState = assetShowFieldsRepository
            .findByNameAndCompanyId(showFields.getName(), showFields.getCompanyId())
            .orElse(showFields);

    if (beforeState != null) {
      Map<String, Object> changes = AuditChangeCalculator.computeMandatoryShowChanges(beforeState, afterState, "show");
      if (!changes.isEmpty()) {
        auditService.logUpdate(AuditModule.ASSET_CUSTOM_FIELD, afterState.getId(), afterState.getName(),
                afterState.getCompanyId(), changes);
      }
    } else {
      auditService.logCreate(AuditModule.ASSET_CUSTOM_FIELD, afterState.getId(), afterState.getName(),
              afterState.getCompanyId(),
              Map.of("name", afterState.getName(), "show", String.valueOf(afterState.isShow())));
    }
  }

  @Operation(summary = "Save Qrdata", description = "Endpoint to save qrdata")
  @PostMapping("/saveQRData")
  @PreAuthorize("@appSecurity.canCreateAny(authentication, 'assets')")
  public void saveQRData(@RequestBody AssetQR qr) {
    // Check if existing config exists to determine CREATE vs UPDATE
    AssetQR before = qrRepository.findByCompanyId(qr.getCompanyId()).orElse(null);
    assetsService.qrDataUpdation(qr);
    if (before == null) {
      auditService.logCreate(AuditModule.ASSET_QR, null, "QR Configuration",
              qr.getCompanyId(), Map.of("type", String.valueOf(qr.getType()),
                      "custom", String.valueOf(qr.getCustom())));
    } else {
      auditService.logUpdateWithComparison(AuditModule.ASSET_QR,
              before.getId(), "QR Configuration", qr.getCompanyId(), before, qr);
    }
  }

  @Operation(summary = "Update Assets With In Active", description = "Endpoint to update assets with in active")
  @PostMapping("/updateAssetsWithInActive")
  @PreAuthorize("@appSecurity.canEditAny(authentication, 'assets')")
  public void updateAssetsWithInActive(@RequestBody String customerId) throws NoSubscriptionError {
    assetsService.updateAssetsWithInActive(customerId);
  }

  @Operation(summary = "Add Category", description = "Endpoint to add category")
  @PostMapping(value = "/addCategory")
  @PreAuthorize("@appSecurity.canCreate(authentication, #categoryDTO.companyId, 'assets')")
  public void addCategory(@RequestBody CategoryDTO categoryDTO) throws Exception {
    assetsService.addCategory(categoryDTO);
    assetCategoryRepository.findByNameAndCompanyId(categoryDTO.getName(), categoryDTO.getCompanyId())
            .ifPresent(cat -> auditService.logCreate(AuditModule.ASSET_CATEGORY,
                    String.valueOf(cat.getAssetCategoryId()), cat.getName(),
                    cat.getCompanyId(),
                    Map.of("categoryId", String.valueOf(cat.getAssetCategoryId()),
                            "name", cat.getName(),
                            "status", cat.getStatus() != null ? cat.getStatus() : "")));
  }

  @Operation(summary = "Add Asset Inspection", description = "Endpoint to add asset inspection")
  @PostMapping(value = "/addAssetInspection")
  @PreAuthorize("@appSecurity.canCreate(authentication, #assetCategoryInspection.companyId, 'inspections')")
  public void addAssetInspection(@RequestBody AssetCategoryInspection assetCategoryInspection) throws NoSubscriptionError {
    assetsService.addAssetInspection(assetCategoryInspection);
    Map<String, Object> changes = new LinkedHashMap<>();
    changes.put("inspectionId", Map.of(
            "old", "",
            "new", String.valueOf(assetCategoryInspection.getAssetCategoryInspectionId())));
    changes.put("name", Map.of(
            "old", "",
            "new", String.valueOf(assetCategoryInspection.getName())));
    changes.putAll(AuditChangeCalculator.computeInspectionStepChanges(
            List.of(), assetCategoryInspection.getSteps()));
    auditService.logCreate(AuditModule.ASSET_INSPECTION,
            String.valueOf(assetCategoryInspection.getAssetCategoryInspectionId()),
            assetCategoryInspection.getName(), assetCategoryInspection.getCompanyId(), changes);
  }

  @Operation(summary = "Add Asset Inspection Instance", description = "Endpoint to add asset inspection instance")
  @PostMapping(value = "/addAssetInspectionInstance")
  @PreAuthorize("@appSecurity.canCreateAny(authentication, 'inspections')")
  public void addAssetInspectionInstance(@RequestBody AssetCategoryInspectionInstance assetCategoryInspection) {
    boolean isUpdate = assetCategoryInspection.getId() != null
            && !assetCategoryInspection.getId().isBlank();
    AssetCategoryInspectionInstance beforeState = isUpdate
            ? findInspectionInstanceBefore(assetCategoryInspection) : null;

    assetsService.addAssetInspectionInstance(assetCategoryInspection);

    AssetCategoryInspectionInstance afterState = findInspectionInstanceAfter(assetCategoryInspection);
    if (isUpdate && beforeState != null) {
      logInspectionInstanceUpdate(beforeState, afterState);
      return;
    }

    String businessAssetId = resolveBusinessAssetId(afterState.getAssetId());
    Map<String, Object> changes = new LinkedHashMap<>();
    changes.put("instanceId", Map.of(
            "old", "",
            "new", String.valueOf(afterState.getAssetCategoryInspectionInstanceId())));
    changes.put("assetId", Map.of("old", "", "new", businessAssetId));
    changes.put("inspectionName", Map.of(
            "old", "",
            "new", String.valueOf(afterState.getAssetCategoryInspectionName())));
    changes.put("status", Map.of(
            "old", "",
            "new", String.valueOf(afterState.getStatus())));
    changes.put("dueDate", Map.of(
            "old", "",
            "new", String.valueOf(afterState.getInspectionDueDate())));
    changes.putAll(AuditChangeCalculator.computeInspectionInstanceValueChanges(null, afterState));
    auditService.logCreate(AuditModule.ASSET_INSPECTION_INSTANCE,
            String.valueOf(afterState.getAssetCategoryInspectionInstanceId()),
            afterState.getAssetCategoryInspectionName(),
            afterState.getCompanyId(), changes);
  }

  // ─── Update endpoints ─────────────────────────────────────────────────────

  @Operation(summary = "Update Asset Inspection Instance", description = "Endpoint to update asset inspection instance")
  @PutMapping(value = "/addAssetInspectionInstance")
  @PreAuthorize("@appSecurity.canEdit(authentication, #assetCategoryInspection.companyId, 'inspections')")
  public void updateAssetInspectionInstance(@RequestBody AssetCategoryInspectionInstance assetCategoryInspection) throws NoSubscriptionError {
    AssetCategoryInspectionInstance beforeState = findInspectionInstanceBefore(assetCategoryInspection);
    assetsService.updateAssetInspectionInstance(assetCategoryInspection);
    AssetCategoryInspectionInstance afterState = findInspectionInstanceAfter(assetCategoryInspection);
    if (beforeState != null) {
      logInspectionInstanceUpdate(beforeState, afterState);
    } else {
      log.warn("Inspection instance audit skipped: could not resolve before-state for mongoId={} businessId={}",
              assetCategoryInspection.getId(), assetCategoryInspection.getAssetCategoryInspectionInstanceId());
    }
  }

  @Operation(summary = "Update Asset Inspection", description = "Endpoint to update asset inspection")
  @PutMapping(value = "/updateAssetInspection")
  @PreAuthorize("@appSecurity.canEdit(authentication, #assetCategoryInspection.companyId, 'inspections')")
  public void updateAssetInspection(@RequestBody AssetCategoryInspection assetCategoryInspection) throws NoSubscriptionError {
    AssetCategoryInspection beforeState = findInspectionTemplateBefore(assetCategoryInspection);
    assetsService.updateAssetInspection(assetCategoryInspection);
    log.info("Update Asset Inspection");

    AssetCategoryInspection afterState = findInspectionTemplateAfter(assetCategoryInspection);
    if (beforeState != null) {
      logInspectionTemplateUpdate(beforeState, afterState);
    } else {
      log.warn("Inspection template audit skipped: could not resolve before-state for mongoId={} businessId={}",
              assetCategoryInspection.getId(), assetCategoryInspection.getAssetCategoryInspectionId());
    }
  }

  @Operation(summary = "Update Category", description = "Endpoint to update category")
  @PutMapping(value = "/updateCategory")
  @PreAuthorize("@appSecurity.canEdit(authentication, #categoryDTO.companyId, 'assets')")
  public void updateCategory(@RequestBody CategoryDTO categoryDTO) throws NoSubscriptionError, CategoryException {
    // Fetch current state before update
    Optional<AssetCategory> beforeStateOpt = assetCategoryRepository.findById(categoryDTO.getId());
    
    assetsService.updateCategory(categoryDTO);
    
    if (beforeStateOpt.isPresent()) {
      AssetCategory afterState = assetCategoryRepository.findById(categoryDTO.getId()).orElse(null);
      if (afterState != null) {
        auditService.logUpdateWithComparison(AuditModule.ASSET_CATEGORY,
                String.valueOf(afterState.getAssetCategoryId()), afterState.getName(),
                afterState.getCompanyId(),
                beforeStateOpt.get(), afterState);
      }
    }
  }

  @Operation(summary = "Update Extra Field Name", description = "Endpoint to update extra field name")
  @PutMapping("/extraFieldName")
  @PreAuthorize("@appSecurity.canEditAny(authentication, 'assets')")
  public ResponseEntity<AssetExtraFieldName> updateExtraFieldName(
          @RequestBody ExtraFieldNameUpdateDTO extraFieldNameUpdateDTO) {
    AssetExtraFieldName before = extraFieldNameRepository.findById(extraFieldNameUpdateDTO.getId()).orElse(null);
    AssetExtraFieldName saved = assetsService.updateExtraFieldName(extraFieldNameUpdateDTO);
    if (before != null) {
      auditService.logUpdateWithComparison(AuditModule.ASSET_CUSTOM_FIELD,
              saved.getId(), saved.getName(), saved.getCompanyId(), before, saved);
    }
    return ResponseEntity.ok(saved);
  }

  // ─── Delete endpoints ─────────────────────────────────────────────────────

  @Operation(summary = "Remove Asset", description = "Endpoint to remove asset")
  @PostMapping("/removeAsset")
  @PreAuthorize("@appSecurity.canDeleteAny(authentication, 'assets')")
  public void removeAsset(@RequestBody String id) throws Exception {
    assetsRepository.findById(id).ifPresent(asset ->
            auditService.logDelete(AuditModule.ASSET,
                    String.valueOf(asset.getAssetId()), asset.getName(),
                    asset.getCompanyId(), Map.of("assetId", String.valueOf(asset.getAssetId()),
                            "name", String.valueOf(asset.getName()))));
    assetsService.removeAsset(id);
  }

  @Operation(summary = "Delete Extra Field", description = "Endpoint to delete extra field")
  @DeleteMapping("/deleteExtraFields/{id}")
  @PreAuthorize("@appSecurity.canDeleteAny(authentication, 'assets')")
  public void deleteExtraField(@PathVariable String id) throws Exception {
    Optional<AssetExtraFields> fieldOpt = extraFieldsRepository.findById(id);
    if (fieldOpt.isEmpty()) {
      assetsService.deleteExtraFields(id);
      return;
    }
    AssetExtraFields field = fieldOpt.get();
    String oldValue = field.getValue();
    String fieldName = field.getName();
    String assetMongoId = field.getAssetId();
    Long companyId = field.getCompanyId();
    assetsService.deleteExtraFields(id);
    assetsRepository.findById(assetMongoId).ifPresent(asset -> {
      if (fieldName != null) {
        auditService.logUpdate(AuditModule.ASSET,
                String.valueOf(asset.getAssetId()), asset.getName(), companyId,
                Map.of(fieldName, Map.of("old", oldValue != null ? oldValue : "", "new", "")));
      }
    });
  }

  @Operation(summary = "Delete Extra Field Name", description = "Endpoint to delete extra field name")
  @DeleteMapping("/deleteExtraFieldName/{id}")
  @PreAuthorize("@appSecurity.canDeleteAny(authentication, 'assets')")
  public void deleteExtraFieldName(@PathVariable String id) throws Exception {
    extraFieldNameRepository.findById(id).ifPresent(field ->
            auditService.logDelete(AuditModule.ASSET_CUSTOM_FIELD, id, field.getName(),
                    field.getCompanyId(), Map.of("name", String.valueOf(field.getName()),
                            "type", String.valueOf(field.getType()))));
    assetsService.deleteAssetExtraField(id);
  }

  @Operation(summary = "Delete File", description = "Endpoint to delete file")
  @DeleteMapping("deleteFile/{id}")
  @PreAuthorize("@appSecurity.canDeleteAny(authentication, 'assets')")
  public void deleteFile(@PathVariable String id) throws NoSubscriptionError {
    assetFileRepository.findById(id).ifPresent(file -> {
      Assets asset = assetsRepository.findById(file.getAssetId()).orElse(null);
      String entityId = asset != null ? String.valueOf(asset.getAssetId()) : file.getAssetId();
      String entityName = asset != null ? asset.getName() : file.getFileName();
      Long companyId = asset != null ? asset.getCompanyId() : file.getCompanyId();
      auditService.logUpdate(AuditModule.ASSET, entityId, entityName, companyId,
              "Deleted file: " + file.getFileName(),
              AuditChangeCalculator.fileDeletedChanges(file.getFileName(), file.getId()));
    });
    assetsService.deleteFile(id);
  }

  @Operation(summary = "Delete Category", description = "Endpoint to delete category")
  @DeleteMapping(value = "/deleteCategory/{id}")
  @PreAuthorize("@appSecurity.canDeleteAny(authentication, 'assets')")
  public void deleteCategory(@PathVariable String id) throws NoSubscriptionError, CategoryDeletionException {
    assetCategoryRepository.findById(id).ifPresent(cat ->
            auditService.logDelete(AuditModule.ASSET_CATEGORY,
                    String.valueOf(cat.getAssetCategoryId()), cat.getName(),
                    cat.getCompanyId(), Map.of(
                            "categoryId", String.valueOf(cat.getAssetCategoryId()),
                            "name", String.valueOf(cat.getName()))));
    assetsService.deleteCategory(id);
  }

  @Operation(summary = "Delete Asset Inspection", description = "Endpoint to delete asset inspection")
  @DeleteMapping(value = "/deleteAssetInspection/{id}")
  @PreAuthorize("@appSecurity.canDeleteAny(authentication, 'inspections')")
  public void deleteAssetInspection(@PathVariable String id) throws NoSubscriptionError {
    assetCategoryInspectionRepository.findById(id).ifPresent(insp ->
            auditService.logDelete(AuditModule.ASSET_INSPECTION,
                    String.valueOf(insp.getAssetCategoryInspectionId()), insp.getName(),
                    insp.getCompanyId(), Map.of(
                            "inspectionId", String.valueOf(insp.getAssetCategoryInspectionId()),
                            "name", String.valueOf(insp.getName()))));
    assetsService.deleteAssetInspection(id);
  }

  @Operation(summary = "Delete Show And Mandatory Field", description = "Endpoint to delete show and mandatory field")
  @DeleteMapping("/deleteShowAndMandatoryField/{name}/{companyId}")
  @PreAuthorize("@appSecurity.canDelete(authentication, #companyId, 'assets')")
  public void deleteShowAndMandatoryField(@PathVariable String name, @PathVariable Long companyId) throws Exception {
    assetsService.deleteShowAndMandatoryFields(companyId, name);
  }

  // ─── Export endpoints ─────────────────────────────────────────────────────

  @Operation(summary = "Export Assets Xlsx", description = "Endpoint to export assets xlsx")
  @GetMapping("/export-asset-xlsx/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public ResponseEntity<byte[]> exportAssetsXlsx(@PathVariable Long companyId) throws IOException {
    List<Assets> assets = assetsRepository.findByCompanyId(companyId);
    List<AssetExtraFieldName> extraFieldNames = extraFieldNameRepository.findByCompanyId(companyId);

    // Fetch all check-in/out records for all assets
    Query q = new Query(Criteria.where("assetId").in(
            assets.stream().map(Assets::getId).collect(Collectors.toList())));
    List<AssetCheckInOut> checkInOutList = mongoTemplate.find(q, AssetCheckInOut.class);

    Workbook workbook = new XSSFWorkbook();
    Sheet sheet = workbook.createSheet("Assets");
    Row header = sheet.createRow(0);
    int col = 0;
    for (String h : new String[]{"ID","Name","AssetId","Category","Customer","CustomerId","Location","Status","Checked In/Out"})
      header.createCell(col++).setCellValue(h);
    for (AssetExtraFieldName ef : extraFieldNames) header.createCell(col++).setCellValue(ef.getName());
    int rowIdx = 1;
    for (Assets asset : assets) {
      Row row = sheet.createRow(rowIdx++);
      int c = 0;
      row.createCell(c++).setCellValue(asset.getId());
      row.createCell(c++).setCellValue(asset.getName());
      row.createCell(c++).setCellValue(asset.getAssetId() != null ? asset.getAssetId().toString() : "");
      row.createCell(c++).setCellValue(asset.getCategory());
      row.createCell(c++).setCellValue(asset.getCustomer());
      row.createCell(c++).setCellValue(asset.getCustomerId());
      row.createCell(c++).setCellValue(asset.getLocation());
      row.createCell(c++).setCellValue(asset.getStatus());

      // Add check-in/out status
      List<AssetCheckInOut> matched = checkInOutList.stream()
              .filter(a -> a.getAssetId().equals(asset.getId())).toList();
      String checkedInOutStatus = !matched.isEmpty() ? matched.get(0).getStatus() : "";
      row.createCell(c++).setCellValue(checkedInOutStatus);

      List<AssetExtraFields> extras = extraFieldsRepository.findByAssetId(asset.getId());
      Map<String, String> extraMap = new HashMap<>();
      for (AssetExtraFields ef : extras) extraMap.put(ef.getName(), ef.getValue());
      for (AssetExtraFieldName ef : extraFieldNames)
        row.createCell(c++).setCellValue(extraMap.getOrDefault(ef.getName(), ""));
    }
    ByteArrayOutputStream bos = new ByteArrayOutputStream();
    workbook.write(bos); workbook.close();
    return ResponseEntity.ok()
            .header("Content-Disposition", "attachment; filename=AssetExport.xlsx")
            .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .body(bos.toByteArray());
  }

  @Operation(summary = "Export Assets", description = "Endpoint to export assets")
  @GetMapping("/export-asset/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public ResponseEntity<byte[]> exportAssets(@PathVariable Long companyId) throws IOException {
    List<Assets> assets = assetsRepository.findByCompanyId(companyId);
    List<AssetExtraFieldName> extraFieldNames = extraFieldNameRepository.findByCompanyId(companyId);
    Query q = new Query(Criteria.where("assetId").in(
            assets.stream().map(Assets::getId).collect(Collectors.toList())));
    List<AssetCheckInOut> checkInOutList = mongoTemplate.find(q, AssetCheckInOut.class);

    Workbook workbook = new XSSFWorkbook();
    Sheet sheet = workbook.createSheet("Assets");
    Row header = sheet.createRow(0);
    int col = 0;
    CellStyle textStyle = workbook.createCellStyle();
    textStyle.setDataFormat(workbook.createDataFormat().getFormat("@"));

    for (String h : new String[]{"ID","Asset Name","Serial Number","Customer","Category","Location","Status","Checked In/Out","Last Handled By","Last Known Location"})
      header.createCell(col++).setCellValue(h);
    for (AssetExtraFieldName ef : extraFieldNames) header.createCell(col++).setCellValue(ef.getName());

    int rowIdx = 1;
    for (Assets asset : assets) {
      Row row = sheet.createRow(rowIdx++);
      int c = 0;
      Cell idCell = row.createCell(c++); idCell.setCellValue(String.valueOf(asset.getAssetId())); idCell.setCellStyle(textStyle);
      Cell nameCell = row.createCell(c++); nameCell.setCellValue(asset.getName() != null ? asset.getName() : ""); nameCell.setCellStyle(textStyle);
      Cell snCell = row.createCell(c++); snCell.setCellValue(asset.getSerialNumber()); snCell.setCellStyle(textStyle);
      row.createCell(c++).setCellValue(asset.getCustomer());
      row.createCell(c++).setCellValue(asset.getCategory());

      String locVal = asset.getLocation(); String locName = "";
      if (locVal != null && !locVal.isBlank()) {
        String[] parts = locVal.split(":", 2);
        if (parts.length == 2) {
          if ("location".equalsIgnoreCase(parts[0]))
            locName = locationRepository.findById(parts[1]).map(Location::getName).orElse("");
          else if ("bin".equalsIgnoreCase(parts[0]))
            locName = binRepository.findById(parts[1]).map(Bin::getBinNumber).orElse("");
        }
      }
      row.createCell(c++).setCellValue(locName);

      String status = asset.getStatus();
      if (status != null && !status.isEmpty())
        status = status.substring(0, 1).toUpperCase() + status.substring(1).toLowerCase();
      row.createCell(c++).setCellValue(status != null ? status : "");

      List<AssetCheckInOut> matched = checkInOutList.stream()
              .filter(a -> a.getAssetId().equals(asset.getId())).toList();

      // Add check-in/out status
      String checkedInOutStatus = !matched.isEmpty() ? matched.get(0).getStatus() : "Checked In";
      Cell checkedCell = row.createCell(c++);
      checkedCell.setCellValue(checkedInOutStatus);
      checkedCell.setCellStyle(textStyle);

      if (!matched.isEmpty()) {
        int len = matched.get(0).getDetailsList().size();
        row.createCell(c++).setCellValue(matched.get(0).getDetailsList().get(len-1).getEmployee());
        row.createCell(c++).setCellValue(matched.get(0).getDetailsList().get(len-1).getUserLocation());
      } else {
        row.createCell(c++).setCellValue(""); row.createCell(c++).setCellValue("");
      }

      List<AssetExtraFields> extras = extraFieldsRepository.findByAssetId(asset.getId());
      Map<String, String> extraMap = new HashMap<>();
      for (AssetExtraFields ef : extras) extraMap.put(ef.getName(), ef.getValue());
      for (AssetExtraFieldName ef : extraFieldNames) {
        Cell cell = row.createCell(c++);
        cell.setCellValue(extraMap.getOrDefault(ef.getName(), ""));
        cell.setCellStyle(textStyle);
      }
    }

    ByteArrayOutputStream bos = new ByteArrayOutputStream();
    workbook.write(bos); workbook.close();
    return ResponseEntity.ok()
            .header("Content-Disposition", "attachment; filename=AssetExport.xlsx")
            .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .body(bos.toByteArray());
  }

  @Operation(summary = "Export Check In Out", description = "Endpoint to export check in out")
  @GetMapping("/export-checkinout-xlsx/{companyId}/{assetId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public ResponseEntity<byte[]> exportCheckInOut(
          @PathVariable Long companyId, @PathVariable String assetId) {

    Optional<AssetCheckInOut> opt = assetCheckInOutRepository.findByCompanyIdAndAssetId(companyId, assetId);
    Optional<Assets> assetDetails = assetsRepository.findById(assetId);
    Optional<CompanyCustomer> companyCustomer = Optional.empty();
    if(assetDetails.get().getCustomerId()!=null) {
     companyCustomer = companyCustomerRepository.findById(assetDetails.get().getCustomerId());
    }else{
        companyCustomer = Optional.empty();
    }
    if (opt.isEmpty()) return ResponseEntity.status(HttpStatus.NO_CONTENT).body(null);

    Workbook workbook = new XSSFWorkbook();
    Sheet sheet = workbook.createSheet("Check In-Out Report");
    String[] headers = {"Asset ID","Asset Name","Customer ID","Customer Name","Action","Action Date","Action Time","Timezone","Location","Username","Notes","IP Address","GeoLocation"};
    Row headerRow = sheet.createRow(0);
    for (int i = 0; i < headers.length; i++) {
      Cell cell = headerRow.createCell(i);
      cell.setCellValue(headers[i]);
      cell.setCellStyle(getHeaderCellStyle(workbook));
    }

    String timeZone = companyInformationRepository.findById(companyId)
            .map(CompanyInformation::getTimeZone)
            .filter(tz -> tz != null && !tz.isBlank())
            .orElse(CompanyTimeZoneUtils.UTC.getId());
    DateTimeFormatter dateFmt = DateTimeFormatter.ofPattern("MM/dd/yyyy");
    DateTimeFormatter timeFmt = DateTimeFormatter.ofPattern("HH:mm:ss");
    List<AssetCheckInOutDetails> details = new ArrayList<>(opt.get().getDetailsList());
    details.sort((d1, d2) -> {
      if (d1.getDate() == null && d2.getDate() == null) {
        return 0;
      }
      if (d1.getDate() == null) {
        return 1;
      }
      if (d2.getDate() == null) {
        return -1;
      }
      return d2.getDate().compareTo(d1.getDate());
    });
    int rowIdx = 1;
    for (AssetCheckInOutDetails d : details) {
      Row row = sheet.createRow(rowIdx++);
      row.createCell(0).setCellValue(assetDetails.get().getAssetId());
      row.createCell(1).setCellValue(assetDetails.get().getName());
      row.createCell(2).setCellValue(
              companyCustomer
                      .map(CompanyCustomer::getCompanyCustomerId)
                      .map(String::valueOf)
                      .orElse("")
      );
      row.createCell(3).setCellValue(assetDetails.get().getCustomer());
      row.createCell(4).setCellValue(d.getStatus() != null ? d.getStatus() : "");
      row.createCell(5).setCellValue(
              CompanyTimeZoneUtils.formatDateForExport(d.getDate(), timeZone, dateFmt));
      row.createCell(6).setCellValue(
              CompanyTimeZoneUtils.formatTimeForExport(d.getDate(), timeZone, timeFmt));
      row.createCell(7).setCellValue(CompanyTimeZoneUtils.timeZoneLabel(timeZone, d.getDate()));
      row.createCell(8).setCellValue(d.getLocation() != null ? d.getLocation() : "");
      row.createCell(9).setCellValue(d.getEmployee() != null ? d.getEmployee() : "");
      row.createCell(10).setCellValue(d.getNotes() != null ? d.getNotes() : "");
      row.createCell(11).setCellValue(d.getIpAddress());
      row.createCell(12).setCellValue(d.getUserLocation());
    }
    for (int i = 0; i < headers.length; i++) sheet.autoSizeColumn(i);

    ByteArrayOutputStream bos = new ByteArrayOutputStream();
    try { workbook.write(bos); workbook.close(); }
    catch (IOException e) { throw new RuntimeException("Error generating Excel", e); }

    return ResponseEntity.ok()
            .header("Content-Disposition", "attachment; filename=CheckInOut_Report_" + assetId + ".xlsx")
            .contentType(MediaType.APPLICATION_OCTET_STREAM)
            .body(bos.toByteArray());
  }

  // New endpoint: download template containing headers (standard + extra fields)
  @Operation(summary = "Download Asset Template", description = "Endpoint to download asset template")
  @GetMapping("/template-download/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public ResponseEntity<byte[]> downloadAssetTemplate(@PathVariable Long companyId) throws IOException {
    byte[] content = assetsService.generateAssetTemplateXlsx(companyId);
    return ResponseEntity.ok()
            .header("Content-Disposition", "attachment; filename=AssetTemplate.xlsx")
            .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .body(content);
  }

  // New endpoint: return template fields (standard + extra) as JSON for UI preview
  @Operation(summary = "Get Asset Template Fields", description = "Endpoint to get asset template fields")
  @GetMapping("/template-fields/{companyId}")
  @PreAuthorize("@appSecurity.canView(authentication, #companyId, 'assets')")
  public ResponseEntity<AssetTemplateFieldsDTO> getAssetTemplateFields(@PathVariable Long companyId) {
    AssetTemplateFieldsDTO fields = assetsService.getTemplateFields(companyId);
    return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(fields);
  }

  // ─── Private helpers ──────────────────────────────────────────────────────

  private Map<String, String> parseColumnMappings(String columnMappings) {
    Map<String, String> map = new HashMap<>();
    try {
      ObjectMapper objectMapper = new ObjectMapper();
      Map<String, String> parsed = objectMapper.readValue(
              columnMappings,
              new TypeReference<Map<String, String>>() {}
      );
      if (parsed != null) {
        parsed.forEach((key, value) -> {
          if (key != null && value != null) {
            map.put(key.trim(), value.trim()); // ✅ trim both key and value
          }
        });
      }
      log.debug("✅ Successfully parsed columnMappings: {}", map);
    } catch (Exception e) {
      log.error("❌ Failed to parse column mappings: {}", columnMappings, e);
    }
    return map;
  }

  /**
   * ✅ Validates if a field value is unique for the given company
   * Checks both standard fields and extra fields
   */
  private boolean isUniqueFieldValid(Long companyId, String fieldName, String fieldValue, String fieldType) {
    return isUniqueFieldValid(companyId, fieldName, fieldValue, fieldType, null);
  }

  private boolean isUniqueFieldValid(Long companyId, String fieldName, String fieldValue, String fieldType,
                                     String excludeAssetId) {
    if (fieldValue == null || fieldValue.trim().isEmpty()) {
      return true; // Empty values are allowed
    }

    try {
      if ("STANDARD".equalsIgnoreCase(fieldType)) {
        // Check standard fields
        Query query = new Query();
        query.addCriteria(Criteria.where("companyId").is(companyId));

        String fieldNameLower = fieldName.toLowerCase();
        switch (fieldNameLower) {
          case "name":
            query.addCriteria(Criteria.where("name").regex("^" + Pattern.quote(fieldValue) + "$", "i"));
            break;
          case "serialnumber":
            query.addCriteria(Criteria.where("serialNumber").regex("^" + Pattern.quote(fieldValue) + "$", "i"));
            break;
          case "customer":
            query.addCriteria(Criteria.where("customer").regex("^" + Pattern.quote(fieldValue) + "$", "i"));
            break;
          case "category":
            query.addCriteria(Criteria.where("category").regex("^" + Pattern.quote(fieldValue) + "$", "i"));
            break;
          case "location":
            query.addCriteria(Criteria.where("location").regex("^" + Pattern.quote(fieldValue) + "$", "i"));
            break;
          default:
            return true;
        }

        List<Assets> existingAssets = mongoTemplate.find(query, Assets.class);
        if (excludeAssetId != null) {
          existingAssets = existingAssets.stream()
                  .filter(a -> !excludeAssetId.equals(a.getId()))
                  .toList();
        }
        return existingAssets.isEmpty();
      } else if ("EXTRA".equalsIgnoreCase(fieldType)) {
        // Check extra fields
        Query extraQuery = new Query();
        extraQuery.addCriteria(Criteria.where("companyId").is(companyId));
        extraQuery.addCriteria(Criteria.where("name").is(fieldName));
        extraQuery.addCriteria(Criteria.where("value").regex("^" + Pattern.quote(fieldValue) + "$", "i"));

        List<AssetExtraFields> existingExtraFields = mongoTemplate.find(extraQuery, AssetExtraFields.class);
        if (excludeAssetId != null) {
          existingExtraFields = existingExtraFields.stream()
                  .filter(e -> !excludeAssetId.equals(e.getAssetId()))
                  .toList();
        }
        return existingExtraFields.isEmpty();
      }
    } catch (Exception e) {
      log.error("Error validating unique field: {}", e.getMessage(), e);
      return false;
    }

    return true;
  }

  /**
   * ✅ Validates all unique fields for the asset before saving
   * Collects ALL violations (not just the first one) and returns:
   * - true if all valid
   * - false if any duplicates found
   * Highlights all problematic fields and provides comprehensive error message
   */
  private boolean validateAllUniqueFieldsForImport(AssetsDTO assetsDTO, Map<String, String> extraFieldValues,
                                                   Long companyId, StringBuilder errorDesc,
                                                   Map<Integer, Boolean> errorCellMap, Map<Integer, String> headerMap,
                                                   Map<String, String> columnMap) {
    return validateAllUniqueFieldsForImport(assetsDTO, extraFieldValues, companyId, errorDesc,
            errorCellMap, headerMap, columnMap, null, "ADDING");
  }

  private boolean validateAllUniqueFieldsForImport(AssetsDTO assetsDTO, Map<String, String> extraFieldValues,
                                                   Long companyId, StringBuilder errorDesc,
                                                   Map<Integer, Boolean> errorCellMap, Map<Integer, String> headerMap,
                                                   Map<String, String> columnMap, String excludeAssetId,
                                                   String importAction) {
    List<AssetUniqueFieldConfiguration> uniqueConfigs;
    try {
      uniqueConfigs = assetUniqueFieldConfigurationRepository.findByCompanyIdAndIsUniqueTrue(companyId);
    } catch (Exception e) {
      // FIX: don't fail every row just because config lookup itself broke.
      log.error("Error loading unique field configuration for company {}: {}", companyId, e.getMessage(), e);
      return true; // fail-open on config load failure
    }

    if (uniqueConfigs == null || uniqueConfigs.isEmpty()) {
      log.debug("No unique field configurations found for company: {}", companyId);
      return true;
    }

    boolean hasViolations = false;
    List<String> violationMessages = new ArrayList<>();

    for (AssetUniqueFieldConfiguration config : uniqueConfigs) {
      String fieldName = config.getFieldName();
      String fieldType = config.getType();
      String fieldValue = null;
      int cellIndex = -1;

      if ("STANDARD".equalsIgnoreCase(fieldType)) {
        switch (fieldName.toLowerCase()) {
          case "name":
            fieldValue = assetsDTO.getName();
            break;
          case "serialnumber":
            fieldValue = assetsDTO.getSerialNumber();
            break;
          case "customer":
            fieldValue = assetsDTO.getCustomer();
            break;
          case "category":
            fieldValue = assetsDTO.getCategory();
            break;
          case "location":
            // FIX: assetsDTO.getLocation() holds "location:<id>" / "bin:<id>",
            // not the raw CSV text — comparing that against stored unique
            // values would basically always report a false violation.
            fieldValue = null;
            break;
        }
      } else if ("EXTRA".equalsIgnoreCase(fieldType)) {
        fieldValue = extraFieldValues.get(fieldName.toLowerCase());
      }

      for (Map.Entry<Integer, String> entry : headerMap.entrySet()) {
        String header = entry.getValue();
        if (columnMap.get(header) != null && columnMap.get(header).equalsIgnoreCase(fieldName)) {
          cellIndex = entry.getKey();
          break;
        }
      }

      if (fieldValue != null && !fieldValue.trim().isEmpty()) {
        boolean isValid;
        try {
          isValid = isUniqueFieldValid(companyId, fieldName, fieldValue, fieldType, excludeAssetId);
        } catch (Exception e) {
          // FIX: don't silently kill the row with a blank error reason —
          // surface the failure into errorDesc and highlight the cell if known.
          log.error("Error checking uniqueness for field {} (value '{}'): {}",
                  fieldName, fieldValue, e.getMessage(), e);
          hasViolations = true;
          violationMessages.add("ERROR WHILE " + importAction + " IN " + fieldName.toUpperCase());
          if (cellIndex >= 0) errorCellMap.put(cellIndex, true);
          continue;
        }

        if (!isValid) {
          hasViolations = true;
          violationMessages.add("ERROR WHILE " + importAction + " IN " + fieldName.toUpperCase());
          if (cellIndex >= 0) errorCellMap.put(cellIndex, true);
          log.warn("Unique field validation failed for {}: {}", fieldName, fieldValue);
        }
      }
    }

    if (hasViolations) {
      for (String violationMessage : violationMessages) {
        appendAssetImportError(errorDesc, violationMessage);
      }
      return false;
    }

    return true;
  }

  private void appendAssetImportError(StringBuilder errorDesc, String message) {
    if (errorDesc.length() > 0) {
      errorDesc.append(", ");
    }
    errorDesc.append(message);
  }

  private long countFileRows(MultipartFile file) {
    try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream()))) {
      return reader.lines().count();
    } catch (IOException e) { return 0; }
  }

  private Map<Integer, String> buildHeaderMap(String[] headers) {
    Map<Integer, String> headerMap = new HashMap<>();
    for (int i = 0; i < headers.length; i++) {
      String header = headers[i]
              .trim()
              .replace("\uFEFF", ""); // ✅ strip BOM wherever it appears
      headerMap.put(i, header);
    }
    return headerMap;
  }

  private boolean isEmptyRow(String[] row) {
    return Arrays.stream(row).map(c -> c == null ? "" : c.trim()).allMatch(String::isEmpty);
  }

  private void sendImportEmail(String email, Workbook workbook, boolean hasErrors, String subject)
          throws MessagingException, IOException {
    String subjectName = resolveUserName(email);
    try (FileOutputStream out = new FileOutputStream("Report.xlsx")) { workbook.write(out); }
    workbook.close();
    MimeMessage message = emailSender.createMimeMessage();
    MimeMessageHelper helper = new MimeMessageHelper(message, true);
    helper.setTo(email);
    helper.setSubject(subject);
    if (hasErrors) {
      helper.setText("Hi " + subjectName + ",\n\nYour import completed with errors. Please check the attached file, fix the issues, and re-upload only the listed rows.\n\nBest regards,\nAssetYug Team");
      helper.addAttachment("AssetAttachment.xlsx", new File("Report.xlsx"));
    } else {
      helper.setText("Hi " + subjectName + ",\n\nYour import completed successfully. All data is now in the system.\n\nBest regards,\nAssetYug Team");
    }
    emailSender.send(message);
  }

  private String resolveUserName(String email) {
    return customerRepository.findByEmail(email)
            .filter(c -> c.getFirstName() != null && c.getLastName() != null)
            .map(c -> c.getFirstName() + " " + c.getLastName())
            .orElse("User");
  }

  private void sendImportNotification(Long companyId, String fileName) {
    Notification notification = new Notification();
    notification.setNotificationType(NotificationType.COMPANY);
    notification.setMessage("Assets imported from: " + fileName);
    notification.setTitle("Asset Import");
    notification.setCreatedAt(LocalDateTime.now());
    notificationService.sendNotificationToCompany(companyId, notification);
  }

  private CellStyle getHeaderCellStyle(Workbook workbook) {
    CellStyle style = workbook.createCellStyle();
    Font font = workbook.createFont();
    font.setBold(true);
    style.setFont(font);
    return style;
  }

  public Location getLocationForBin(Bin bin) {
    if (bin.getLocationId() != null)
      return locationRepository.findById(bin.getLocationId().toString()).orElse(null);
    return null;
  }

  private CellStyle createErrorCellStyle(Workbook workbook) {
    CellStyle errorStyle = workbook.createCellStyle();
    errorStyle.setFillForegroundColor(IndexedColors.RED.getIndex());
    errorStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
    return errorStyle;
  }

  private Map<String, String> toAssetExtraFieldsMap(String assetId) {
    List<AssetExtraFields> fields = extraFieldsRepository.findByAssetId(assetId);
    if (fields == null || fields.isEmpty()) {
      return Collections.emptyMap();
    }
    return fields.stream()
            .collect(Collectors.toMap(
                    AssetExtraFields::getName,
                    f -> f.getValue() != null ? f.getValue() : "",
                    (a, b) -> b));
  }

  private String resolveAssetExtraFieldOldValue(AssetExtraFieldsDTO extraFieldsDTO) {
    if (extraFieldsDTO.getId() != null && !extraFieldsDTO.getId().isBlank()) {
      return extraFieldsRepository.findById(extraFieldsDTO.getId())
              .map(AssetExtraFields::getValue)
              .orElse(null);
    }
    if (extraFieldsDTO.getAssetId() != null && extraFieldsDTO.getName() != null) {
      return extraFieldsRepository.findByNameAndAssetId(extraFieldsDTO.getName(), extraFieldsDTO.getAssetId())
              .map(AssetExtraFields::getValue)
              .orElse(null);
    }
    return null;
  }

  private void auditAssetExtraFieldValueChange(AssetExtraFieldsDTO extraFieldsDTO, String oldValue) {
    if (extraFieldsDTO.getAssetId() == null || extraFieldsDTO.getName() == null) {
      return;
    }
    if (Objects.equals(oldValue, extraFieldsDTO.getValue())) {
      return;
    }
    // First-time field value is included on CREATE audit when saving via PUT /addassets
    if (oldValue == null || oldValue.isBlank()) {
      return;
    }
    assetsRepository.findById(extraFieldsDTO.getAssetId()).ifPresent(asset -> {
      Map<String, Object> fieldChange = Map.of(
              extraFieldsDTO.getName(),
              Map.of(
                      "old", oldValue != null ? oldValue : "",
                      "new", extraFieldsDTO.getValue() != null ? extraFieldsDTO.getValue() : ""));
      auditService.logUpdate(AuditModule.ASSET,
              String.valueOf(asset.getAssetId()), asset.getName(),
              asset.getCompanyId(), fieldChange);
    });
  }

  private String resolveBusinessAssetId(String mongoAssetId) {
    if (mongoAssetId == null || mongoAssetId.isBlank()) {
      return mongoAssetId;
    }
    return assetsRepository.findById(mongoAssetId)
            .map(asset -> String.valueOf(asset.getAssetId()))
            .orElse(mongoAssetId);
  }

  /**
   * Resolves an internal location/bin storage value ("location:mongoId" or "bin:mongoId")
   * to a human-readable name for audit log display.
   */
  private String resolveLocationValue(String locationValue) {
    if (locationValue == null || locationValue.isBlank()) {
      return locationValue;
    }
    String[] parts = locationValue.split(":", 2);
    if (parts.length == 2) {
      if ("location".equalsIgnoreCase(parts[0])) {
        return locationRepository.findById(parts[1])
                .map(Location::getName)
                .orElse(locationValue);
      }
      if ("bin".equalsIgnoreCase(parts[0])) {
        return binRepository.findById(parts[1])
                .map(Bin::getBinNumber)
                .orElse(locationValue);
      }
    }
    return locationValue;
  }

  /**
   * Resolves the "location" key in a changes map from internal IDs to human-readable names.
   */
  @SuppressWarnings("unchecked")
  private void resolveLocationInChanges(Map<String, Object> changes) {
    if (!changes.containsKey("location")) {
      return;
    }
    Object locationChange = changes.get("location");
    if (locationChange instanceof Map<?, ?> changeDetail) {
      Map<String, Object> resolved = new java.util.LinkedHashMap<>();
      resolved.put("old", resolveLocationValue(
              changeDetail.get("old") != null ? changeDetail.get("old").toString() : null));
      resolved.put("new", resolveLocationValue(
              changeDetail.get("new") != null ? changeDetail.get("new").toString() : null));
      changes.put("location", resolved);
    }
  }

  private AssetCategoryInspection findInspectionTemplateBefore(AssetCategoryInspection incoming) {
    if (incoming == null) {
      return null;
    }
    if (incoming.getId() != null && !incoming.getId().isBlank()) {
      Optional<AssetCategoryInspection> byMongoId = assetCategoryInspectionRepository.findById(incoming.getId());
      if (byMongoId.isPresent()) {
        return byMongoId.get();
      }
    }
    if (incoming.getAssetCategoryInspectionId() != null && incoming.getCompanyId() != null) {
      return assetCategoryInspectionRepository
              .findByAssetCategoryInspectionIdAndCompanyId(
                      incoming.getAssetCategoryInspectionId(), incoming.getCompanyId())
              .orElse(null);
    }
    return null;
  }

  private AssetCategoryInspection findInspectionTemplateAfter(AssetCategoryInspection incoming) {
    if (incoming.getId() != null && !incoming.getId().isBlank()) {
      return assetCategoryInspectionRepository.findById(incoming.getId()).orElse(incoming);
    }
    if (incoming.getAssetCategoryInspectionId() != null && incoming.getCompanyId() != null) {
      return assetCategoryInspectionRepository
              .findByAssetCategoryInspectionIdAndCompanyId(
                      incoming.getAssetCategoryInspectionId(), incoming.getCompanyId())
              .orElse(incoming);
    }
    return incoming;
  }

  private AssetCategoryInspectionInstance findInspectionInstanceBefore(
          AssetCategoryInspectionInstance incoming) {
    if (incoming == null) {
      return null;
    }
    if (incoming.getId() != null && !incoming.getId().isBlank()) {
      Optional<AssetCategoryInspectionInstance> byMongoId =
              assetCategoryInspectionInstanceRepository.findById(incoming.getId());
      if (byMongoId.isPresent()) {
        return byMongoId.get();
      }
    }
    if (incoming.getAssetCategoryInspectionInstanceId() != null && incoming.getCompanyId() != null) {
      return assetCategoryInspectionInstanceRepository
              .findByAssetCategoryInspectionInstanceIdAndCompanyId(
                      incoming.getAssetCategoryInspectionInstanceId(), incoming.getCompanyId())
              .orElse(null);
    }
    return null;
  }

  private AssetCategoryInspectionInstance findInspectionInstanceAfter(
          AssetCategoryInspectionInstance incoming) {
    if (incoming.getId() != null && !incoming.getId().isBlank()) {
      return assetCategoryInspectionInstanceRepository.findById(incoming.getId()).orElse(incoming);
    }
    if (incoming.getAssetCategoryInspectionInstanceId() != null && incoming.getCompanyId() != null) {
      return assetCategoryInspectionInstanceRepository
              .findByAssetCategoryInspectionInstanceIdAndCompanyId(
                      incoming.getAssetCategoryInspectionInstanceId(), incoming.getCompanyId())
              .orElse(incoming);
    }
    return incoming;
  }

  private void logInspectionTemplateUpdate(
          AssetCategoryInspection beforeState, AssetCategoryInspection afterState) {
    Map<String, Object> changes = AuditChangeCalculator.computeChanges(beforeState, afterState);
    changes.putAll(AuditChangeCalculator.computeInspectionStepChanges(
            beforeState.getSteps(), afterState.getSteps()));
    auditService.logUpdate(AuditModule.ASSET_INSPECTION,
            String.valueOf(afterState.getAssetCategoryInspectionId()),
            afterState.getName(), afterState.getCompanyId(), changes);
  }

  private void logInspectionInstanceUpdate(
          AssetCategoryInspectionInstance beforeState, AssetCategoryInspectionInstance afterState) {
    Map<String, Object> changes = AuditChangeCalculator.computeChanges(beforeState, afterState);
    changes.putAll(AuditChangeCalculator.computeInspectionInstanceValueChanges(beforeState, afterState));
    String oldAssetId = resolveBusinessAssetId(beforeState.getAssetId());
    String newAssetId = resolveBusinessAssetId(afterState.getAssetId());
    if (!Objects.equals(oldAssetId, newAssetId)) {
      Map<String, Object> assetIdChange = new LinkedHashMap<>();
      assetIdChange.put("old", oldAssetId);
      assetIdChange.put("new", newAssetId);
      changes.put("assetId", assetIdChange);
    }
    auditService.logUpdate(AuditModule.ASSET_INSPECTION_INSTANCE,
            String.valueOf(afterState.getAssetCategoryInspectionInstanceId()),
            afterState.getAssetCategoryInspectionName(),
            afterState.getCompanyId(), changes);
  }

  @Operation(summary = "Get Inspection Frequency", description = "Inspection setup frequencies for an asset")
  @GetMapping("/getInspectionFrequency/{assetId}")
  @PreAuthorize("@appSecurity.canViewAny(authentication, 'inspections')")
  public List<AssetInspectionFrequency> getInspectionFrequency(@PathVariable String assetId) {
    return assetInspectionFrequencyRepository.findByAssetId(assetId);
  }

  @Operation(summary = "Add Inspection Frequency", description = "Save inspection template frequency for an asset")
  @PostMapping("/addInspectionFrequency")
  @PreAuthorize("@appSecurity.canCreateAny(authentication, 'inspections') or @appSecurity.canEditAny(authentication, 'inspections')")
  public AssetInspectionFrequency addInspectionFrequency(@RequestBody AssetInspectionFrequency frequency) {
    if (frequency.getAssetId() == null
        || frequency.getAssetId().isBlank()
        || frequency.getInspectionTemplateId() == null
        || frequency.getInspectionTemplateId().isBlank()
        || frequency.getNumberOfDays() == null
        || frequency.getNumberOfDays() <= 0) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "Inspection template and number of days are required");
    }

    if (frequency.getLastInspectionDate() != null && !frequency.getLastInspectionDate().isBlank()) {
      LocalDate lastInspectionDate = LocalDate.parse(frequency.getLastInspectionDate());
      frequency.setNextInspectionDate(
          lastInspectionDate.plusDays(frequency.getNumberOfDays()).toString());
    } else {
      frequency.setLastInspectionDate(null);
      frequency.setNextInspectionDate(null);
    }

    if (frequency.getId() != null && frequency.getId().isBlank()) {
      frequency.setId(null);
    }

    List<AssetInspectionFrequency> sameTemplate =
        assetInspectionFrequencyRepository.findByAssetIdAndInspectionTemplateId(
            frequency.getAssetId(), frequency.getInspectionTemplateId());
    String incomingId = frequency.getId();
    if (!sameTemplate.isEmpty()) {
      AssetInspectionFrequency kept = sameTemplate.get(0);
      frequency.setId(kept.getId());
      for (int i = 1; i < sameTemplate.size(); i++) {
        assetInspectionFrequencyRepository.deleteById(sameTemplate.get(i).getId());
      }
      if (incomingId != null && !incomingId.isBlank() && !incomingId.equals(kept.getId())) {
        assetInspectionFrequencyRepository.deleteById(incomingId);
      }
    }

    return assetInspectionFrequencyRepository.save(frequency);
  }

  /** Asset check-in/out routes have no companyId in the path; use the asset owner's timezone for JSON dates. */
  private void applyAssetCompanyTimeZone(String assetId) {
    assetsRepository.findById(assetId).map(Assets::getCompanyId).ifPresent(companyId ->
        companyInformationRepository.findById(companyId).ifPresent(info ->
            CompanyTimeZoneContext.set(
                CompanyTimeZoneUtils.zoneOrUtc(info.getTimeZone()))));
  }
}

