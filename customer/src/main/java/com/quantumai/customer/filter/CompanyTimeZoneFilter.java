package com.quantumai.customer.filter;

import com.quantumai.customer.context.CompanyTimeZoneContext;
import com.quantumai.customer.repository.CompanyInformationRepository;
import com.quantumai.customer.repository.UsersRepository;
import com.quantumai.customer.util.CompanyTimeZoneUtils;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.lang.NonNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Loads company timeZone into request context. Does not change request/response bodies itself.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 10)
@RequiredArgsConstructor
public class CompanyTimeZoneFilter extends OncePerRequestFilter {

  private static final Pattern COMPANY_ID_IN_PATH = Pattern.compile("/(\\d{5,})(?:/|$)");

  private final CompanyInformationRepository companyInformationRepository;
  private final UsersRepository usersRepository;

  @Override
  protected void doFilterInternal(
      @NonNull HttpServletRequest request,
      @NonNull HttpServletResponse response,
      @NonNull FilterChain filterChain) throws ServletException, IOException {
    try {
      Long companyId = resolveCompanyId(request);
      if (companyId != null) {
        companyInformationRepository.findById(companyId).ifPresent(info ->
            CompanyTimeZoneContext.set(CompanyTimeZoneUtils.zoneOrUtc(info.getTimeZone())));
      }
      filterChain.doFilter(request, response);
    } finally {
      CompanyTimeZoneContext.clear();
    }
  }

  private Long resolveCompanyId(HttpServletRequest request) {
    Long fromHeader = parseLong(request.getHeader("companyId"));
    if (fromHeader != null) {
      return fromHeader;
    }
    Matcher matcher = COMPANY_ID_IN_PATH.matcher(request.getRequestURI());
    if (matcher.find()) {
      return parseLong(matcher.group(1));
    }
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.isAuthenticated() && !"anonymousUser".equals(auth.getPrincipal())) {
      return usersRepository.findByEmail(auth.getName())
          .map(u -> u.getCompanyId())
          .orElse(null);
    }
    return null;
  }

  private Long parseLong(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    try {
      return Long.parseLong(value.trim());
    } catch (NumberFormatException e) {
      return null;
    }
  }
}
