package io.digisic.credit.config;

import java.nio.charset.StandardCharsets;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.config.annotation.method.configuration.EnableGlobalMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configuration.WebSecurityConfigurerAdapter;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import io.digisic.credit.security.JwtTokenFilterConfigurer;
import io.digisic.credit.security.JwtTokenProvider;
import io.digisic.credit.service.UserSecurityService;
import io.digisic.credit.util.Constants;
import io.digisic.credit.util.Patterns;


@Configuration
@EnableWebSecurity(debug=false)
@EnableGlobalMethodSecurity(prePostEnabled=true)
public class SecurityConfig extends WebSecurityConfigurerAdapter
{
	private static final String[] PUBLIC = {
			
			Constants.URI_WEBJARS_RES, 
	    	Constants.URI_CSS_RES, 
	    	Constants.URI_SCSS_RES, 
	    	Constants.URI_FONTS_RES, 
	    	Constants.URI_JS_RES, 
	    	Constants.URI_IMAGES_RES, 
	    	Constants.URI_ROOT,
	    	Constants.URI_H2_CONSOLE,
	    	Constants.URI_SWAGGER_UI,
	    	Constants.URI_SWAGGER_RES,
	    	Constants.URI_OPENAPI_DOCS
	};
	
	
	@Autowired
	private UserSecurityService userSecurityService;
	
	@Autowired
	private JwtTokenProvider jwtTokenProvider;
	
	@Bean
	@Override
	public AuthenticationManager authenticationManagerBean() throws Exception {
       return super.authenticationManagerBean();
	}
  
	/*
	 * BCrypt only uses the first 72 bytes of a password; reject longer ones
	 * (CVE-2025-22228 has no OSS Spring Security 5.8 fix).
	 */
	@Bean
	public static BCryptPasswordEncoder encoder() {
		return new BCryptPasswordEncoder() {
			@Override
			public String encode(CharSequence rawPassword) {
				if (rawPassword != null && rawPassword.toString().getBytes(StandardCharsets.UTF_8).length > 72) {
					throw new IllegalArgumentException("password cannot be more than 72 bytes");
				}
				return super.encode(rawPassword);
			}

			@Override
			public boolean matches(CharSequence rawPassword, String encodedPassword) {
				return (rawPassword == null || rawPassword.toString().getBytes(StandardCharsets.UTF_8).length <= 72)
						&& super.matches(rawPassword, encodedPassword);
			}
		};
	}
  
	protected void configure(HttpSecurity http) throws Exception {
    
		http.csrf().disable()
			.exceptionHandling().accessDeniedPage(Constants.URI_API_AUTH)
			.and()
			.sessionManagement().sessionCreationPolicy(SessionCreationPolicy.STATELESS)
			.and()
			.antMatcher(Constants.URI_ALL)
			.authorizeRequests()
				.antMatchers(PUBLIC).permitAll()
				.antMatchers(HttpMethod.GET, Constants.URI_API_HEALTHCHECK).permitAll()
				.antMatchers(HttpMethod.POST, Constants.URI_API_AUTH).permitAll()
				.anyRequest().hasRole(Patterns.ROLE_API)
			.and()
				.apply(new JwtTokenFilterConfigurer(jwtTokenProvider));
			
    
	
		// Needed to support the h2-console interface
		http.headers().frameOptions().disable();
  }
  
	@Autowired
	public void configureGlobal(AuthenticationManagerBuilder auth) throws Exception {
		auth.userDetailsService(userSecurityService).passwordEncoder(encoder());
	}
}