package io.digisic.credit.config;

import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletRequestWrapper;
import javax.servlet.http.HttpServletResponse;

import org.springdoc.core.GroupedOpenApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.filter.OncePerRequestFilter;

import io.digisic.credit.util.Constants;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;

@Configuration
public class SwaggerConfig {
	
	private static final String JWT_TOKEN_REF = "bearerToken";
	
	@Bean
	public GroupedOpenApi api() {
		return GroupedOpenApi.builder()
				.group("api")
				.packagesToScan("io.digisic.credit.controller")
				.pathsToMatch("/api/**")
				.build();
	}
	
	@Bean
	public OpenAPI apiInfo(@Value("${server.servlet.context-path:/}") String contextPath) {
		return new OpenAPI()
				.servers(List.of(new Server().url(contextPath)))
				.info(new Info()
						.title("Digital Credit API")
						.version("v1")
						.description("Digital Credit API provides Administration and User functionality through API Endpoints.")
						.termsOfService("Terms of Service")
						.contact(new Contact().name("Digital Credit").url("www.demo.io").email("digitalcredit@demo.io"))
						.license(new License().name("License of API").url("API License URL")))
				.components(new Components().addSecuritySchemes(JWT_TOKEN_REF,
						new SecurityScheme()
								.type(SecurityScheme.Type.APIKEY)
								.in(SecurityScheme.In.HEADER)
								.name(Constants.API_AUTH_HEADER)))
				.addSecurityItem(new SecurityRequirement().addList(JWT_TOKEN_REF));
	}

	/*
	 * springdoc stores one OpenAPI document per request locale and never evicts it,
	 * even with springdoc.cache.disabled, so pin the public docs to the default locale.
	 */
	@Bean
	public FilterRegistrationBean<OncePerRequestFilter> openApiLocaleFilter() {
		FilterRegistrationBean<OncePerRequestFilter> registration = new FilterRegistrationBean<>(new OncePerRequestFilter() {
			@Override
			protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
					throws ServletException, IOException {
				chain.doFilter(new HttpServletRequestWrapper(request) {
					@Override
					public String getHeader(String name) {
						return HttpHeaders.ACCEPT_LANGUAGE.equalsIgnoreCase(name) ? null : super.getHeader(name);
					}

					@Override
					public Enumeration<String> getHeaders(String name) {
						return HttpHeaders.ACCEPT_LANGUAGE.equalsIgnoreCase(name) ? Collections.emptyEnumeration() : super.getHeaders(name);
					}

					@Override
					public Locale getLocale() {
						return Locale.getDefault();
					}

					@Override
					public Enumeration<Locale> getLocales() {
						return Collections.enumeration(List.of(Locale.getDefault()));
					}
				}, response);
			}
		});
		registration.addUrlPatterns("/v3/api-docs", "/v3/api-docs/*", "/v3/api-docs.yaml", "/v3/api-docs.yaml/*");
		return registration;
	}

}
