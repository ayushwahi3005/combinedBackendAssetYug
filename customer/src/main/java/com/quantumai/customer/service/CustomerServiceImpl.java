package com.quantumai.customer.service;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.UserRecord;
import com.google.firebase.auth.UserRecord.UpdateRequest;
import com.quantumai.customer.dto.*;
import com.quantumai.customer.entity.*;
import com.quantumai.customer.entity.IdGenerator.*;
import com.quantumai.customer.entity.IdGenerator.AssetIdTable;
import com.quantumai.customer.entity.IdGenerator.CompanyCustomerIdTable;
import com.quantumai.customer.exception.*;
import com.quantumai.customer.repository.*;
import com.quantumai.customer.security.JwtService;
import com.quantumai.customer.util.CompanyTimeZoneUtils;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.*;
import lombok.extern.slf4j.Slf4j;
import org.modelmapper.ModelMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationResults;
import org.springframework.data.mongodb.core.aggregation.ConvertOperators;
import org.springframework.data.mongodb.core.aggregation.LookupOperation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.bson.types.ObjectId;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import com.quantumai.customer.entity.Location;
import com.quantumai.customer.entity.Bin;
import com.quantumai.customer.dto.SimpleBinDTO;
import com.quantumai.customer.dto.LocationWithBinsDTO;

@Service
@Slf4j
public class CustomerServiceImpl implements CustomerService {

  @Autowired private CustomerRepository customerRepository;
  @Autowired private CustomerSubscribedRepository customerSubscribedRepository;

  @Autowired private CompanyInformationRepository companyInformationRepository;

  @Autowired private CustomRoleRepository customRoleRepository;

  @Autowired private AccountLockInfoRepository accountLockInfoRepository;

  @Autowired private LocationRepository locationRepository;
  @Autowired private ImportHistoryRepository importHistoryRepository;

  @Autowired private BinRepository binRepository;

//  @Autowired private Bin

  @Autowired JwtService jwtService;

  @Autowired private JavaMailSender mailSender;

  @Autowired private CustomerStripeDetailsRepository customerStripeDetailsRepository;

  @Autowired private AdminRepository adminRepository;

  @Autowired private UsersRepository usersRepository;

  @Autowired private MongoTemplate mongoTemplate;

  private final Map<String, OTPEntry> customerOtpStorage = new HashMap<>();

  @Autowired
  //	@Qualifier("customerAuthenticationProvider")
  private AuthenticationManager authenticationManager;

  private ModelMapper modelMapper = new ModelMapper();

  @Autowired private PasswordEncoder passwordEncoder;

  @Autowired private UserService userService;

  @Autowired CompanyPrimaryKeyTableRepository companyPrimaryKeyTableRepository;

  @Autowired CompanyCustomerRepository companyCustomerRepository;

  @Autowired CompanyCustomerIdTableRepository companyCustomerIdTableRepository;

  @Autowired AssetsRepository assetsRepository;

  @Autowired AssetIdTableRepository assetIdTableRepository;

  @Autowired AssetQRRepository assetQRRepository;

  private static final String SEQ_ID = "company_sequence";

  @Autowired private AssetCategoryIdGeneratorRepository assetCategoryIdGeneratorRepository;

  @Autowired private CompanyCustomerCategoryIdGeneratorRepository companyCustomerCategoryIdGeneratorRepository;

  @Autowired private TrialService trialService;

  @Autowired private RolesIdGeneratorRepository rolesIdGeneratorRepository;

  @Autowired private LocationIdGeneratorRepository locationIdGeneratorRepository;

  @Autowired private BinIdGeneratorRepository binIdGeneratorRepository;

  @Autowired private UserIdGeneratorRepository userIdGeneratorRepository;

  @Autowired private BlacklistedEmailRepository blacklistedEmailRepository;


  @Override
  public BaseResponseDTO addCustomer(CustomerDTO customerDTO) throws Exception {
    // TODO Auto-generated method stub
    //		System.out.print("---------------->Called");
    if (customerDTO == null) {
      throw new Exception("Empty User");
    }
    if (customerRepository.existsByEmail(customerDTO.getEmail())) {
      throw new UserAlreadyPresentException("User Already Present");
    }

    // Check if email is blacklisted (previously had trial, account deleted)
    boolean isBlacklisted = blacklistedEmailRepository.existsByEmail(customerDTO.getEmail());

    Customer customer = modelMapper.map(customerDTO, Customer.class);
    customer.setRole("ADMIN");
    customer.setPassword(passwordEncoder.encode(customerDTO.getPassword()));
    Customer savedCustomer = customerRepository.save(customer);
    Optional<CustomRole> customRoleOptional= customRoleRepository.findByTypeAndCompanyId(RoleType.STANDARD,customerDTO.getCompanyId());
    Users users=new Users();
    users.setLastLogin(LocalDateTime.now());
    customRoleOptional.ifPresent(users::setRole);
    users.setEmail(customer.getEmail());
    users.setStatus(UserStatusEnum.active);
    users.setFirstName(customer.getFirstName());
    users.setLastName(customer.getLastName());
    users.setTitle("ADMIN");
    users.setCompanyId(customer.getCompanyId());
    users.setMobileNumber(customer.getMobileNumber());
    userIdGeneratorRepository.findByCompanyId(users.getCompanyId()).ifPresentOrElse((data)->{
      Long seq= data.getSeq();
      users.setUserId(seq);
      data.setSeq(seq+1);
      userIdGeneratorRepository.save(data);
    }, ()->{
      users.setUserId(1L);
      UserIdGenerator userIdGenerator=new UserIdGenerator();
      userIdGenerator.setSeq(2L);
      userIdGenerator.setCompanyId(users.getCompanyId());
      userIdGeneratorRepository.save(userIdGenerator);
    });
    usersRepository.save(users);
    
    // Initialize free trial only if email is not blacklisted
    if (!isBlacklisted) {
      trialService.initializeTrial(savedCustomer.getEmail(), savedCustomer.getCompanyId());
    }

    BaseResponseDTO baseResponseDTO = new BaseResponseDTO();
    baseResponseDTO.setSucess(true);
    if (isBlacklisted) {
      baseResponseDTO.setMessage("Account created. You have previously used a free trial. Please subscribe to a plan to use the application.");
    } else {
      baseResponseDTO.setMessage("User Successfully Created with 3-day free trial");
    }

    // Admin admin = new Admin();
    // admin.setEmail(customer.getEmail());
    // admin.setRole("ADMIN");
    // admin.setPassword(passwordEncoder.encode("admin"));
    // adminRepository.save(admin);

    // Add User In Customer as ADMIN

    return baseResponseDTO;
  }

  @Override
  public CustomerDTO getCustomer(String email) throws Exception {
    // TODO Auto-generated method stub
    if (email.isEmpty()) {
      throw new Exception("Empty email");
    }
    Optional<Customer> customer = customerRepository.findByEmail(email);
    CustomerDTO customerDTO = modelMapper.map(customer.get(), CustomerDTO.class);
    return customerDTO;
  }

  @Override
  public void sentResetOTP(String email) throws NoEmailFoundException {

    Optional<Customer> customer = customerRepository.findByEmail(email);
    if (customer.isPresent()) {
      String otp = String.valueOf((int) (Math.random() * 900000) + 100000); // Generate 6-digit OTP
      OTPEntry otpEntry = new OTPEntry();
      otpEntry.setOtp(otp);
      otpEntry.setCreateTime(LocalDateTime.now());
      customerOtpStorage.put(email, otpEntry);
      SimpleMailMessage message = new SimpleMailMessage();
      message.setTo(email);
      message.setSubject("Your OTP for Password Reset - AssetYug");
      message.setText("Hi  "+customer.get().getFirstName()+",\n" +
              "\n" +
              "We received a request to reset the password for your AssetYug account.\n" +
              "\n" +
              "Please use the following One-Time Password (OTP) to proceed with resetting your password:\n" +
              "\n" +
              "OTP: ["+otp+"]\n" +
              "\n" +
              "This OTP is valid for [5] minutes. Please do not share this code with anyone for security reasons.\n" +
              "\n" +
              "If you did not request a password reset, please ignore this email—no changes will be made to your account.\n" +
              "\n" +
              "If you need any help or additional information, feel free to reach out.\n" +
              "\n" +
              "\n" +
              "Best regards,\n" +
              "AssetYug Team");
      mailSender.send(message);
    } else {
      throw new NoEmailFoundException("No Such Email");
    }
  }

  @Override
  public void updatePassword(String email, String otp, String password)
      throws FirebaseAuthException, OTPException, NoEmailFoundException, SamePasswordException {
        
    if (otp.equals(customerOtpStorage.get(email).getOtp())
        && customerOtpStorage
            .get(email)
            .getCreateTime()
            .isAfter(LocalDateTime.now().minusMinutes(5))) {
              // System.out.println("Inside OTP");
      Optional<Customer> customer = customerRepository.findByEmail(email);
      if (customer.isPresent()) {
        Customer myCustomer = customer.get();
        if(passwordEncoder.matches(password, myCustomer.getPassword())){
          throw new SamePasswordException("New password cannot be the same as the current password");
        }
        myCustomer.setPassword(passwordEncoder.encode(password));
        customerRepository.save(myCustomer);
        //        log.info("Updated Password: {}",password);
        FirebaseAuth.getInstance();

        // Retrieve user record based on email
        UserRecord userRecord = FirebaseAuth.getInstance().getUserByEmail(email);

        // Get user ID
        String userId = userRecord.getUid();
        UpdateRequest request = new UpdateRequest(userId).setPassword(password);

        // Update the user in Firebase
        UserRecord updatedUser = FirebaseAuth.getInstance().updateUser(request);

        SimpleMailMessage message = new SimpleMailMessage();
        message.setTo(email);
        message.setSubject("Password Successfully Updated - AssetYug");
        message.setText(
                "Hi " + customer.get().getFirstName() + ",\n" +
                        "\n" +
                        "Your AssetYug account password has been successfully updated.\n" +
                        "\n" +
                        "If you made this change, no further action is required.\n" +
                        "\n" +
                        "If you did NOT make this change, your account may be at risk. Please contact us immediately so we can secure your account.\n" +


                        "\n" +
                        "For security reasons, we recommend changing your password immediately if you did not authorize this update.\n" +
                        "\n" +
                        "Best regards,\n" +
                        "AssetYug Team"
        );
        mailSender.send(message);
        customerOtpStorage.remove(email);
      } else {
        throw new NoEmailFoundException("No such Email");
      }

    } else {
      if(customerOtpStorage
      .get(email)
      .getCreateTime()
      .isAfter(LocalDateTime.now().minusMinutes(5))){
        throw new OTPException("OTP is wrong or expired");
      }
      else{
      customerOtpStorage.remove(email);
      throw new OTPException("OTP is wrong or expired");
      }
    }
  }

  @Override
  public Boolean checkCustomer(String email) throws Exception {
    if (email.isEmpty()) {
      throw new Exception("Empty email");
    }
    Optional<Customer> customer = customerRepository.findByEmail(email);

    return customer.isPresent();
  }

  @Override
  public CustomerSubscribedDTO getCustomerSubscription(String email) throws NoSubscriptionError {
    // TODO Auto-generated method stub
    if (email.isEmpty()) {
      throw new NoSubscriptionError("Empty email");
    }
    Optional<CustomerSubscribed> customerSubscribed = customerSubscribedRepository.findById(email);

    if (customerSubscribed.isEmpty()
        || customerSubscribed.get().getLastDate().isBefore(LocalDate.now())) {
      throw new NoSubscriptionError("No subscription");
    }

    CustomerSubscribedDTO customerSubscribedDTO =
        modelMapper.map(customerSubscribed.get(), CustomerSubscribedDTO.class);
    return customerSubscribedDTO;
  }

  @Override
  public void addSubscription(String email) throws Exception {
    // TODO Auto-generated method stub
    if (email.isEmpty()) {
      throw new Exception("Empty email");
    }
    Optional<CustomerSubscribed> optionalCustomerSubscribed =
        customerSubscribedRepository.findById(email);
    CustomerSubscribed customerSubscribed = new CustomerSubscribed();

    if (optionalCustomerSubscribed.isEmpty()) {
      customerSubscribed.setEmail(email);
      customerSubscribed.setLastDate(LocalDate.now().plusMonths(1));
      customerSubscribed.setSubscription(true);
    } else {
      customerSubscribed = optionalCustomerSubscribed.get();
      customerSubscribed.setLastDate(LocalDate.now().plusMonths(1));
      customerSubscribed.setSubscription(true);
    }

    customerSubscribedRepository.save(customerSubscribed);
  }

  @Override
  public AuthenticationResponseDTO authenticate(
      AuthenticationRequestDTO authenticationRequestDTO, String deviceId) throws Exception {
    // TODO Auto-generated method stub
    authenticationManager.authenticate(
        new UsernamePasswordAuthenticationToken(
            authenticationRequestDTO.getEmail(), authenticationRequestDTO.getPassword()));
    var user =
        customerRepository
            .findByEmail(authenticationRequestDTO.getEmail())
            .orElseThrow(() -> new Exception("Not Present"));
    var jwtToken = jwtService.generateToken(user, deviceId);
    return AuthenticationResponseDTO.builder().token(jwtToken).build();
  }

  @Override
  public AuthenticationResponseDTO getLoginToken(String email, String password, String deviceId)
      throws WrongCredentialException, UserNotFound,UserInActiveException {
    // TODO Auto-generated method stub
    Optional<Customer> customer = customerRepository.findByEmail(email);
    Optional<Users> optionalUsers=usersRepository.findByEmail(email);
//    System.out.println("////" + customer);
    //    log.info("Pswd {} {}",passwordEncoder.encode(password),customer.get().getPassword()
    //    );
    if (customer.isEmpty()) {
      throw new UserNotFound("User Not Associated to any company");
    }
    else if(optionalUsers.isPresent()&&optionalUsers.get().getStatus()==UserStatusEnum.inActive){
      throw new UserInActiveException("User is inactive");
    }
   else if (passwordEncoder.matches(password, customer.get().getPassword())) {

      var jwtToken = jwtService.generateToken(customer.get(), deviceId);
      userService.updateLastLogin(customer.get().getEmail(),customer.get().getCompanyId());

      return AuthenticationResponseDTO.builder()
          .token(jwtToken)
          .role(customer.get().getRole())
          .build();

    } else {
      throw new WrongCredentialException("Wrong Credential");
    }
    //		System.out.print(customer);

  }

  private void addDummyData(Long companyId,String email) {

    // Create Dummy CompanyCustomer
    Optional<CompanyCustomerIdTable> companyCustomerIdTableOptional =
        companyCustomerIdTableRepository.findByCompanyId(companyId);
    CompanyCustomer companyCustomer = new CompanyCustomer();
    companyCustomer.setCompanyId(companyId);
    companyCustomer.setName("Alex");
    //    companyCustomer.setCategory("Retail");
    companyCustomer.setStatus("active");
    companyCustomer.setPhone("+1-555-123-4567");
    companyCustomer.setEmail("johndoe@example.com");
    companyCustomer.setAddress("123 Main Street");
//    companyCustomer.setApartment("Apt 4B");
    companyCustomer.setCity("Buffalo");
    companyCustomer.setState("New York");
    companyCustomer.setZipCode("14201");
    companyCustomer.setUpdatedAt(LocalDateTime.now().toString());

    if (companyCustomerIdTableOptional.isEmpty()) {
      companyCustomer.setCompanyCustomerId(1);
      CompanyCustomerIdTable myidTable = new CompanyCustomerIdTable();
      myidTable.setTableId(2);
      myidTable.setCompanyId(companyId);
      companyCustomerIdTableRepository.save(myidTable);

    } else {

      CompanyCustomerIdTable idTable = companyCustomerIdTableOptional.get();
      companyCustomer.setCompanyCustomerId(idTable.getTableId());
      idTable.updateId();
      companyCustomerIdTableRepository.save(idTable);
    }

    CompanyCustomer savedCustomer = companyCustomerRepository.save(companyCustomer);

    // Create Dummy Asset
    Assets assets = new Assets();
    Optional<AssetIdTable> optionalIdTable = assetIdTableRepository.findByCompanyId(companyId);
    if (optionalIdTable.isEmpty()) {
      assets.setAssetId(1);
      AssetIdTable myidTable = new AssetIdTable();
      myidTable.setTableId(2);
      myidTable.setCompanyId(companyId);
      assetIdTableRepository.save(myidTable);
    } else {

      AssetIdTable idTable = optionalIdTable.get();
      assets.setAssetId(idTable.getTableId());
      idTable.updateId();
      assetIdTableRepository.save(idTable);
    }
    assets.setCustomerId(savedCustomer.getId());
    assets.setCustomer(savedCustomer.getName());
    assets.setStatus("active");
    assets.setName("Asset1");
    assets.setSerialNumber("10000");
    assets.setEmail(email);
    assets.setLocation("Buffalo");
    assets.setUpdatedAt(LocalDateTime.now().toString());
    assets.setCompanyId(companyId);
    assetsRepository.save(assets);

    // AssetQr
    AssetQR assetQR = new AssetQR();
    assetQR.setType("1");
    assetQR.setCustom("Custom Text");
    assetQR.setOptional("Optional Text");
    assetQR.setCompanyId(companyId);

    assetQRRepository.save(assetQR);
  }

  @Override
  public void addCompanyInformation(CompanyInformation companyInformation) throws Exception {
    // TODO Auto-generated method stub
    String email = companyInformation.getCustomerEmail();
    Optional<CompanyInformation> myCompanyInformation =
        companyInformationRepository.findByCustomerEmail(email);
    if (myCompanyInformation.isEmpty()) {
      //			customRoleRepository
      Optional<CompanyPrimaryKeyTable> companyPrimaryKeyTableOptional =
          companyPrimaryKeyTableRepository.findById(SEQ_ID);
      if (companyPrimaryKeyTableOptional.isEmpty()) {
        throw new Exception("Sequence Database Not Found");
      }
      CompanyPrimaryKeyTable companyPrimaryKeyTable = companyPrimaryKeyTableOptional.get();
      Long id = companyPrimaryKeyTable.getSeq();
      companyInformation.setId(id);
      companyPrimaryKeyTable.setSeq(id + 1);
      companyPrimaryKeyTableRepository.save(companyPrimaryKeyTable);

      CompanyInformation ci = companyInformationRepository.save(companyInformation);
      addDummyData(ci.getId(),ci.getCustomerEmail());
      initAssetCategorySequenceForCompany(ci.getId());
      initCompanyCustomerCategorySequenceForCompany(ci.getId());
      CustomRole customRole = new CustomRole();
      rolesIdGeneratorRepository.findByCompanyId(ci.getId()).ifPresentOrElse((data)->{
        Long seqId=data.getSeq();
        customRole.setCustomRoleId(seqId);
        data.setSeq(seqId+1);
        rolesIdGeneratorRepository.save(data);

      }, ()->{
        customRole.setCustomRoleId(1L);
        RolesIdGenerator rolesIdGenerator=new RolesIdGenerator();
        rolesIdGenerator.setSeq(2L);
        rolesIdGenerator.setCompanyId(ci.getId());
        rolesIdGeneratorRepository.save(rolesIdGenerator);
      });


      customRole.setCompanyId(ci.getId());
      customRole.setName("ADMIN");
      customRole.setStatus("active");
      customRole.setType(RoleType.STANDARD);
      customRole.setAssets(CustomRoleType.full);
      customRole.setCustomers(CustomRoleType.full);
      customRole.setWorkOrders(CustomRoleType.full);
      customRole.setUsers(CustomRoleType.full);
      customRole.setRoleAndPermissions(CustomRoleType.full);
      customRole.setImports(CustomRoleType.full);
      customRole.setCategory(CustomRoleType.full);
      customRole.setInventory(CustomRoleType.full);
      customRole.setInspections(CustomRoleType.full);

      customRoleRepository.save(customRole);

    } else {
      companyInformation.setId(myCompanyInformation.get().getId());
      companyInformationRepository.save(companyInformation);
    }
  }

  @Override
  public CompanyInformation getcompanyInformation(Long companyId) {
    // TODO Auto-generated method stub

    Optional<CompanyInformation> myCompanyInformation =
        companyInformationRepository.findById(companyId);
    if (myCompanyInformation.isEmpty()) {
      return null;
    } else {

      return myCompanyInformation.get();
    }
  }

  @Override
  public CompanyIdDTO getCompanyId(String email) {
    // TODO Auto-generated method stub
    Optional<Customer> myCompanyInformation = customerRepository.findByEmail(email);
    if (myCompanyInformation.isEmpty()) {
      return null;
    } else {
      Customer companyInformation = myCompanyInformation.get();
      CompanyIdDTO companyIdDTO = new CompanyIdDTO();
      companyIdDTO.setCompanyName(companyInformation.getCompanyName());
      companyIdDTO.setId(companyInformation.getCompanyId());
      return companyIdDTO;
    }
  }

  @Override
  public BaseResponseDTO addUsers(CustomerDTO customerDTO) {
    // TODO Auto-generated method stub
    Customer customer = modelMapper.map(customerDTO, Customer.class);

    customer.setPassword(passwordEncoder.encode(customerDTO.getPassword()));
    customerRepository.save(customer);
    BaseResponseDTO baseResponseDTO = new BaseResponseDTO();
    baseResponseDTO.setSucess(true);
    baseResponseDTO.setMessage("User Successfully Created");
    Optional<Users> optionalUser = usersRepository.findByEmail(customerDTO.getEmail());
    if (optionalUser.isPresent()) {
      Users myUser=optionalUser.get();
      myUser.setStatus(UserStatusEnum.active);
      userIdGeneratorRepository.findByCompanyId( myUser.getCompanyId()).ifPresentOrElse((data)->{
        Long seq= data.getSeq();
        myUser.setUserId(seq);
        data.setSeq(seq+1);
        userIdGeneratorRepository.save(data);
      }, ()->{
        myUser.setUserId(1L);
        UserIdGenerator userIdGenerator=new UserIdGenerator();
        userIdGenerator.setSeq(2L);
        userIdGenerator.setCompanyId(myUser.getCompanyId());
        userIdGeneratorRepository.save(userIdGenerator);
      });
      usersRepository.save(myUser);
    }

    return baseResponseDTO;
  }

  @Override
  public List<String> activeUsers(Long companyId) {
    // TODO Auto-generated method stub
    List<Customer> customerList = customerRepository.findByCompanyId(companyId);
    List<String> myCustomerList = new ArrayList<>();
    customerList.stream()
        .forEach(
            (x) -> {
              myCustomerList.add(x.getEmail());
            });
    return myCustomerList;
  }

  @Override
  public AccountLockInfoDTO getAccountInfo(String email) {
    // TODO Auto-generated method stub
    AccountLockInfoDTO accountLockInfoDTO = null;
    Optional<AccountLockInfo> accountLockInfoOptional =
        accountLockInfoRepository.findByCustomerEmail(email);
    if (accountLockInfoOptional.isPresent()) {
      AccountLockInfo accountLockInfo = accountLockInfoOptional.get();
      accountLockInfoDTO = modelMapper.map(accountLockInfo, AccountLockInfoDTO.class);
    }
    return accountLockInfoDTO;
  }

  @Override
  public void updateAccountInfo(AccountLockInfoDTO accountLockInfoDTO) {
    // TODO Auto-generated method stub
    AccountLockInfo accountLockInfo = modelMapper.map(accountLockInfoDTO, AccountLockInfo.class);
    accountLockInfoRepository.save(accountLockInfo);
  }

  @Override
  public void deleteUser(Long companyId, String email) throws CustomerException {
    // TODO Auto-generated method stub

    Optional<Customer> customerOptional =
        customerRepository.findByEmailAndCompanyId(email, companyId);
    if (customerOptional.isPresent()) {
      System.out.println("Deleting cutomer :" + email);
      customerRepository.delete(customerOptional.get());
    } else {
      throw new CustomerException("Customer Not Present");
    }
  }

  @Override
  public void addRoleAndPermission(CustomRoleDTO customRoleDTO) {
    // TODO Auto-generated method stub
    //		customRoleRepository
    CustomRole customRole = modelMapper.map(customRoleDTO, CustomRole.class);
    rolesIdGeneratorRepository.findByCompanyId(customRole.getCompanyId()).ifPresentOrElse((data)->{
      Long seqId=data.getSeq();
      customRole.setCustomRoleId(seqId);
      data.setSeq(seqId+1);
      rolesIdGeneratorRepository.save(data);

    }, ()->{
      customRole.setCustomRoleId(1L);
      RolesIdGenerator rolesIdGenerator=new RolesIdGenerator();
      rolesIdGenerator.setSeq(2L);
      rolesIdGenerator.setCompanyId(customRole.getCompanyId());
      rolesIdGeneratorRepository.save(rolesIdGenerator);
    });
    System.out.print("-------> permission" + customRole.getAssets());
    customRoleRepository.save(customRole);
  }

  @Override
  public void deleteRoleAndPermission(String customRoleId) throws RoleDeletionException {
    // TODO Auto-generated method stub
    Optional<CustomRole> customRoleOptional = customRoleRepository.findById(customRoleId);
    if (customRoleOptional.isPresent()) {
      Long count =customerRepository.countByRoleAndCompanyId(customRoleOptional.get().getName(), customRoleOptional.get().getCompanyId());
//          countByRoleName(
//              customRoleOptional.get().getName(), customRoleOptional.get().getCompanyId());
      if (count == 0) {
        customRoleRepository.delete(customRoleOptional.get());
      } else {
        throw new RoleDeletionException("Error in deleting role");
      }
    }
  }

  @Override
  public List<CustomRoleDTO> getRoleAndPermission(Long companyId) {
    // TODO Auto-generated method stub
    List<CustomRole> customRoleList = customRoleRepository.findByCompanyId(companyId);
    List<CustomRoleDTO> customRoleDTOList = new ArrayList<>();
    customRoleList.stream()
        .forEach(
            (x) -> {
              CustomRoleDTO customRoleDTO = modelMapper.map(x, CustomRoleDTO.class);
              customRoleDTOList.add(customRoleDTO);
            });
    return customRoleDTOList;
  }

  @Override
  public CountNameByRole countByRoleName(String name, Long companyId) {
    // TODO Auto-generated method stub
    Long count = customerRepository.countByRoleAndCompanyId(name, companyId);
    List<UserNameEmail> userList=new ArrayList<>();
    customerRepository.findByRoleAndCompanyId(name, companyId).forEach((data)->{

      UserNameEmail userDataRecord=new UserNameEmail(data.getFirstName()+" "+data.getLastName(),data.getEmail());
        userList.add(userDataRecord);

    });
    CountNameByRole countNameByRole=new CountNameByRole();
    countNameByRole.setTotalCount(count);
    countNameByRole.setUsers(userList);
    return countNameByRole;


  }

  @Override
  public CustomRoleDTO roleAndPermissionByName(Long companyId, String name) {
    // TODO Auto-generated method stub
    Optional<CustomRole> customRoleOptional =
        customRoleRepository.findByNameAndCompanyId(name, companyId);
    if (customRoleOptional.isEmpty()) {
      return null;
    }

    CustomRoleDTO customRoleDTO = modelMapper.map(customRoleOptional.get(), CustomRoleDTO.class);

    return customRoleDTO;
  }

  @Override
  public Location addLocation(Location location) throws LocationAlreadyPresentException {
    // location.setId(null);
    System.out.println(location);
    if(locationRepository.findByCompanyIdAndName(location.getCompanyId(), location.getName()).isPresent()){
      throw new LocationAlreadyPresentException("Location With Given Name Already Present");
    }
    // location.setStatus(StatusEnum.active);
    Optional<Location> optionalParentLoc=locationRepository.findByCompanyIdAndId(location.getCompanyId(), location.getParentLocation());
      optionalParentLoc.ifPresent(value -> location.setParentLocationName(value.getName()));
    locationIdGeneratorRepository.findByCompanyId(location.getCompanyId()).ifPresentOrElse((data)->{
      Long seq=data.getSeq();
      data.setSeq(seq+1);
      location.setLocationId(seq);
      locationIdGeneratorRepository.save(data);
    },()->{
      LocationIdGenerator  locationIdGenerator=new LocationIdGenerator();
      location.setLocationId(1L);
      locationIdGenerator.setSeq(2L);
      locationIdGenerator.setCompanyId(location.getCompanyId());
      locationIdGeneratorRepository.save(locationIdGenerator);
    });
    return locationRepository.save(location);
  }
  @Override
  public Location updateLocation(Location location){
    // location.setId(null);
    System.out.println(location);

    // location.setStatus(StatusEnum.active);
    Optional<Location> optionalParentLoc=locationRepository.findByCompanyIdAndId(location.getCompanyId(), location.getParentLocation());
      optionalParentLoc.ifPresent(value -> location.setParentLocationName(value.getName()));
    locationRepository.findById(location.getId()).ifPresent((data)->{
      location.setLocationId(data.getLocationId());
    });
    return locationRepository.save(location);
  }
  @Override
  public List<Location> getAllLocation(Long companyId) {
    List<Location> myLocations = new ArrayList<>();
    
    myLocations = locationRepository.findByCompanyId(companyId);


    return myLocations;
  }

  @Override
  public List<Location> getAllActiveLocation(Long companyId) {
    List<Location> myLocations = new ArrayList<>();

    myLocations = locationRepository.findByCompanyId(companyId).stream().filter((data)->data.getStatus().equals(StatusEnum.active)).collect(Collectors.toList());


    return myLocations;
  }

  @Override
  public void deleteLocation(String id) throws LocationDeletionException {
    Optional<Location> locOptinal=locationRepository.findById(id);
    if(locOptinal.isPresent()){
        Location location=locOptinal.get();
      List<Assets> assetList=assetsRepository.findByCompanyIdAndLocation(location.getCompanyId(),"location:"+id);
      if(assetList.size()>0){
        throw new LocationDeletionException("Location is assigned to assets, cannot delete");
      }
      locationRepository.deleteById(id);
    }

  }

  @Override
  public Bin addBin(BinDTO binDTO) throws BinAlreadyPresentException {
      Optional<Location> location = locationRepository.findById(binDTO.getLocationId());
      if (location.isEmpty()) {
          throw new RuntimeException("Location not found with id: " + binDTO.getLocationId());
      }
      if(!binRepository.findByCompanyIdAndBinNumberIgnoreCaseAndLocationId(binDTO.getCompanyId(), binDTO.getBinNumber(), location.get()).isEmpty()){
        throw new BinAlreadyPresentException("Bin with given number already exists in this location");
      }
      
      Bin bin = new Bin();
      if(binDTO.getId()!=null){
        bin.setId(binDTO.getId());
      }
      bin.setLocationId(location.get());
      bin.setBinNumber(binDTO.getBinNumber());
      bin.setCompanyId(binDTO.getCompanyId());
      bin.setStatus(StatusEnum.active);
    binIdGeneratorRepository.findByCompanyId(binDTO.getCompanyId()).ifPresentOrElse((data)->{
      Long seqId=data.getSeq();
      data.setSeq(seqId+1);
      bin.setBinId(seqId);
      binIdGeneratorRepository.save(data);
    },()->{
      bin.setBinId(1L);
      BinIdGenerator binIdGenerator=new BinIdGenerator();
      binIdGenerator.setSeq(2L);
      binIdGenerator.setCompanyId(binDTO.getCompanyId());
      binIdGeneratorRepository.save(binIdGenerator);
    });
      // System.out.println("==========------------------------------->"+binDTO.toString());
      return binRepository.save(bin);
  }

  @Override
  public List<BinDTO> getAllBin(Long companyId) {
       List<Bin> myBins = new ArrayList<>();
    
       myBins = binRepository.findByCompanyId(companyId);
       List<BinDTO> binDTOList=new ArrayList<>();
       myBins.forEach(ele->{
        BinDTO myBinDTO=new BinDTO(ele.getId(), ele.getBinId(), ele.getLocationId().getId(),ele.getLocationId().getName(),ele.getBinNumber(),ele.getStatus(),ele.getCompanyId());
        binDTOList.add(myBinDTO);
       });
       return binDTOList;
    // First, convert the locationId to string in a $project stage


    // Aggregation agg =
    //     Aggregation.newAggregation(
    //         Aggregation.match(Criteria.where("companyId").is(companyId)),
    //         Aggregation.project()
    //             .and("id").as("id")
    //             .and("binNumber").as("binNumber")
    //             .and("status").as("status")
    //             .and("companyId").as("companyId")
    //             .and("locationId").as("locationId"),
    //         Aggregation.lookup("location", "locationId", "_id", "locationDetails"),
    //         Aggregation.unwind("locationDetails", true),
    //         Aggregation.project("id", "binNumber", "status", "companyId", "locationId")
    //             .and("locationDetails.name").as("locationName"));

    // AggregationResults<BinDTO> results = mongoTemplate.aggregate(agg, "bin", BinDTO.class);
    // return results.getMappedResults();
  }
// ...
  @Override
  public List<LocationWithBinsDTO> getLocationsWithBins(Long companyId) {
    // First, get all locations for the company
    List<Location> locations = mongoTemplate.find(
        Query.query(Criteria.where("companyId").is(companyId)), 
        Location.class
    );

    List<LocationWithBinsDTO> result = new ArrayList<>();
    
    for (Location location : locations) {
        // For each location, find its bins
        List<Bin> bins = mongoTemplate.find(
            Query.query(Criteria.where("locationId.$id").is(new ObjectId(location.getId()))
                .and("companyId").is(companyId)),
            Bin.class
        );
        
        // Convert bins to SimpleBinDTO
        List<SimpleBinDTO> binDTOs = bins.stream()
            .map(bin -> {
                SimpleBinDTO dto = new SimpleBinDTO();
                dto.setId(bin.getId());
                dto.setBinNumber(bin.getBinNumber());
                return dto;
            })
            .collect(Collectors.toList());
        
        // Create LocationWithBinsDTO
        LocationWithBinsDTO dto = new LocationWithBinsDTO();
        dto.setId(location.getId());
        dto.setName(location.getName());
        dto.setBins(binDTOs);
        
        result.add(dto);
    }
    System.out.println("----------------.......-------->>>>"+result);
    return result;
  }

  @Override
  public void deleteBin(String id) throws LocationDeletionException {
    Optional<Bin> binOptinal=binRepository.findById(id);
    if(binOptinal.isPresent()){
      Bin bin=binOptinal.get();
      List<Assets> assetList=assetsRepository.findByCompanyIdAndLocation(bin.getCompanyId(),"bin:"+id);
      if(assetList.size()>0){
        throw new LocationDeletionException("Bin is assigned to assets, cannot delete");
      }
      binRepository.deleteById(id);
    }

  }

  @Override
  public ImportHistory addImportHistory(ImportHistory importHistory) {
    return importHistoryRepository.save(importHistory);
  }

  @Override
  public Page<ImportHistoryDTO> getImportHistoryList(Long companyId, int page, int size) {
    //		Pageable pageable = PageRequest.of(page, size);
    Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "date"));
    String timeZone = resolveCompanyTimeZone(companyId);
    return importHistoryRepository.findByCompanyId(companyId, pageable)
        .map(dto -> formatImportHistoryDates(dto, timeZone));
  }

  @Override
  public void updateImportHistory(ImportHistory importHistory) {
    importHistoryRepository.save(importHistory);
  }

  @Override
  public void addCardDetails(CustomerStripeDetails customerStripeDetails) {
    Optional<CustomerStripeDetails> optionalCustomerCardDetails =
        customerStripeDetailsRepository.findByCompanyId(customerStripeDetails.getCompanyId());
    optionalCustomerCardDetails.ifPresent(
        cardDetails -> customerStripeDetails.setId(cardDetails.getId()));
    customerStripeDetailsRepository.save(customerStripeDetails);
  }

  @Override
  public CustomerStripeDetails getCardDetails(Long companyId) {
    Optional<CustomerStripeDetails> optionalCustomerCardDetails =
        customerStripeDetailsRepository.findByCompanyId(companyId);
    return optionalCustomerCardDetails.orElse(null);
  }

  @Override
  public void deleteCardDetails(String id) {
    customerStripeDetailsRepository.deleteById(id);
  }

  @Override
  public void cancelImportHistory(Long companyId, String importHistoryId) throws Exception {
    Optional<ImportHistory> optionalImportHistory =
        importHistoryRepository.findById(importHistoryId);
    if (optionalImportHistory.isEmpty()) {
      throw new Exception("Import History Not Found");
    }
    ImportHistory importHistory = optionalImportHistory.get();
    if (!importHistory.getCompanyId().equals(companyId)) {
      throw new Exception("Import History Not Found for this company");
    }
    importHistory.setStatus("Cancelled");
    importHistoryRepository.save(importHistory);
  }

  @Override
  public Page<ImportHistoryDTO> getImportHistoryListWithDateFilter(Long companyId, int pageNumber, int pageSize, String startDate, String endDate) {
    Pageable pageable = PageRequest.of(pageNumber, pageSize, Sort.by(Sort.Direction.DESC, "date"));

    String timeZone = companyInformationRepository.findById(companyId)
        .map(CompanyInformation::getTimeZone)
        .filter(tz -> tz != null && !tz.isBlank())
        .orElse(CompanyTimeZoneUtils.UTC.getId());

    LocalDate start = LocalDate.parse(startDate);
    LocalDate end = LocalDate.parse(endDate);
    LocalDateTime startDateTime = CompanyTimeZoneUtils.toUtc(start.atStartOfDay(), timeZone);
    LocalDateTime endDateTime = CompanyTimeZoneUtils.toUtc(end.plusDays(1).atStartOfDay(), timeZone);

    log.info("Import history filter UTC range: {} to {} (company tz: {})", startDateTime, endDateTime, timeZone);

    return importHistoryRepository.findByCompanyIdAndDateBetween(companyId, startDateTime, endDateTime, pageable)
        .map(dto -> formatImportHistoryDates(dto, timeZone));
  }

  private String resolveCompanyTimeZone(Long companyId) {
    return companyInformationRepository.findById(companyId)
        .map(CompanyInformation::getTimeZone)
        .filter(tz -> tz != null && !tz.isBlank())
        .orElse(CompanyTimeZoneUtils.UTC.getId());
  }

  private ImportHistoryDTO formatImportHistoryDates(ImportHistoryDTO dto, String timeZone) {
    dto.setDateFormatted(
        CompanyTimeZoneUtils.formatImportHistoryDateForResponse(dto.getDate(), timeZone));
    return dto;
  }
  private LocalDateTime parseToLocalDateTime(String dateString) {
    try {
      // Try parsing as ZonedDateTime (with timezone like '2026-02-01T16:04:58.082Z')
      return ZonedDateTime.parse(dateString).toLocalDateTime();
    } catch (DateTimeParseException e) {
      // Fall back to LocalDate (just date like '2026-01-24')
      return LocalDate.parse(dateString).atStartOfDay();
    }
  }

  public void initAssetCategorySequenceForCompany(Long companyId) {
//    String sequenceId = companyId + "_asset_category_sequence";
    if (assetCategoryIdGeneratorRepository.findByCompanyId(companyId).isEmpty()) {
      AssetCategoryIdGenerator seqDoc = new AssetCategoryIdGenerator();
      seqDoc.setSeq(1L);
      seqDoc.setCompanyId(companyId);
      assetCategoryIdGeneratorRepository.save(seqDoc);
    }
  }

  public void initCompanyCustomerCategorySequenceForCompany(Long companyId) {
//    String sequenceId = companyId + "_asset_category_sequence";
    if (companyCustomerCategoryIdGeneratorRepository.findByCompanyId(companyId).isEmpty()) {
      CompanyCustomerCategoryIdGenerator seqDoc = new CompanyCustomerCategoryIdGenerator();
      seqDoc.setSeq(1L);
      seqDoc.setCompanyId(companyId);
      companyCustomerCategoryIdGeneratorRepository.save(seqDoc);
    }
  }

  @Override
  public Bin updateBin(BinDTO binDTO) {
    // TODO Auto-generated method stub
    Optional<Location> location = locationRepository.findById(binDTO.getLocationId());
      if (location.isEmpty()) {
          throw new RuntimeException("Location not found with id: " + binDTO.getLocationId());
      }
      
      Bin bin = new Bin();
      if(binDTO.getId()!=null){
        bin.setId(binDTO.getId());
      }
      bin.setLocationId(location.get());
      bin.setBinNumber(binDTO.getBinNumber());
      bin.setCompanyId(binDTO.getCompanyId());
      bin.setStatus(binDTO.getStatus());
      binRepository.findById(binDTO.getId()).ifPresent((data)->{
        bin.setBinId(data.getBinId());
      });
      // System.out.println("==========------------------------------->"+binDTO.toString());
      return binRepository.save(bin);
  }
}
