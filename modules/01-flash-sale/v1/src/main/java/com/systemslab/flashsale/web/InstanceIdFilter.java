package com.systemslab.flashsale.web;

import com.systemslab.flashsale.config.FlashSaleProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/** Puts {@code X-Lab-Instance} on every response so HA demos show which node answered. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class InstanceIdFilter extends OncePerRequestFilter {

  private final String instanceId;

  public InstanceIdFilter(FlashSaleProperties props) {
    this.instanceId = props.instanceId() == null || props.instanceId().isBlank()
        ? "local"
        : props.instanceId();
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    response.setHeader("X-Lab-Instance", instanceId);
    // Browser JS can read this header from fetch()
    response.setHeader("Access-Control-Expose-Headers", "X-Lab-Instance");
    filterChain.doFilter(request, response);
  }
}
