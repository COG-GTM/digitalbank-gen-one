package io.digisic.bank.config;

import java.security.SecureRandom;
import java.util.Base64;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.config.annotation.method.configuration.EnableGlobalMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configuration.WebSecurityConfigurerAdapter;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.session.SimpleRedirectSessionInformationExpiredStrategy;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.authentication.rememberme.JdbcTokenRepositoryImpl;
import org.springframework.security.web.authentication.rememberme.PersistentTokenBasedRememberMeServices;
import org.springframework.security.web.authentication.rememberme.PersistentTokenRepository;
import org.springframework.security.web.csrf.MissingCsrfTokenException;
import org.springframework.security.web.session.HttpSessionEventPublisher;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import io.digisic.bank.security.JwtTokenFilterConfigurer;
import io.digisic.bank.security.JwtTokenProvider;
import io.digisic.bank.service.UserSecurityService;
import io.digisic.bank.util.Constants;
import io.digisic.bank.util.Patterns;

@Configuration
@EnableWebSecurity(debug=false)
@EnableGlobalMethodSecurity(prePostEnabled=true)
public class MultiHttpSecurityConfig {

	@Autowired
	private UserSecurityService userSecurityService;
	
	private static final String[] PUBLIC = {
		
			Constants.URI_WEBJARS_RES, 
	    	Constants.URI_CSS_RES, 
	    	Constants.URI_SCSS_RES, 
	    	Constants.URI_FONTS_RES, 
	    	Constants.URI_JS_RES, 
	    	Constants.URI_IMAGES_RES, 
	    	Constants.URI_REGISTER, 
	    	Constants.URI_ABOUT_RES, 
	    	Constants.URI_CONTACT_RES, 
	    	Constants.URI_ERROR_RES,
	    	Constants.URI_ROOT,
	    	Constants.URI_SIGNUP,
	    	Constants.URI_FAVICON_RES
	    	
	};
	
	// Administrative / diagnostic surfaces: ADMIN only unless explicitly opened for local development
	private static final String[] ADMIN_SURFACES = {
			
			Constants.URI_H2_CONSOLE,
	    	// "/**" also covers trailing-slash variants Spring MVC maps to the same handler
	    	Constants.URI_SWAGGER_UI + "/**",
	    	Constants.URI_SWAGGER_V2 + "/**",
	    	Constants.URI_SWAGGER_RES,
	    	Constants.URI_SWAGGER_CONF,
	    	Constants.URI_MANAGER_RES
	};
	
	@Bean
	public HttpSessionEventPublisher httpSessionEventPublisher() {
	    return new HttpSessionEventPublisher();
	}
  
	@Bean
	public BCryptPasswordEncoder encoder() {
		return new BCryptPasswordEncoder();
	}
	
	// Persistent remember-me tokens: revoked on logout and password change, rotated on use, stolen-cookie replay detected
	@Bean
	public PersistentTokenRepository rememberMeTokens(DataSource dataSource) {
		JdbcTokenRepositoryImpl tokens = new JdbcTokenRepositoryImpl();
		tokens.setDataSource(dataSource);
		return tokens;
	}
		
	@Configuration
    @Order(1)                                                        
    public static class ApiWebSecurityConfigurationAdapter extends WebSecurityConfigurerAdapter {
		
		@Autowired
		private JwtTokenProvider jwtTokenProvider;
		
		@Bean
		@Override
		public AuthenticationManager authenticationManagerBean() throws Exception {
	       return super.authenticationManagerBean();
		}
		
		
        protected void configure(HttpSecurity http) throws Exception {
        	
        	http.csrf().disable()
        		.exceptionHandling().accessDeniedPage(Constants.URI_API_AUTH)
        		.and()
        		.sessionManagement().sessionCreationPolicy(SessionCreationPolicy.STATELESS)
        		.and()
        		.antMatcher(Constants.URI_API_ALL)
        		.authorizeRequests()
        			.antMatchers(HttpMethod.POST, Constants.URI_API_AUTH).permitAll()
        			.antMatchers(HttpMethod.GET, Constants.URI_API_HEALTHCHECK).permitAll()
        			.anyRequest()
        			.hasRole(Patterns.ROLE_API)
        			.and()
        			.apply(new JwtTokenFilterConfigurer(jwtTokenProvider));
   
        }
    }
	
	@Configuration                                                   
    public static class FormLoginWebSecurityConfigurerAdapter extends WebSecurityConfigurerAdapter {
		
		private static final Logger LOG = LoggerFactory.getLogger(FormLoginWebSecurityConfigurerAdapter.class);
		
		@Autowired
		private PersistentTokenRepository rememberMeTokens;
		
		@Autowired
		private UserSecurityService userSecurityService;
		
		@Value("${io.digisic.max.sessions:3}")
		private String propMaxSessions;
		
		@Value("${io.digisic.remember-me.key:}")
		private String propRememberMeKey;
		
		@Value("${io.digisic.remember-me.validity-seconds:86400}")
		private int propRememberMeValidity;
		
		@Value("${io.digisic.dev.admin-surfaces-public:false}")
		private boolean devAdminSurfacesPublic;
		
		@Value("${spring.h2.console.enabled:false}")
		private boolean h2ConsoleEnabled;
		
		@Value("${spring.h2.console.path:/h2-console}")
		private String h2ConsolePath;
		
		static String resolveRememberMeKey(String configuredKey) {
			
			if (configuredKey != null && !configuredKey.trim().isEmpty())
				return configuredKey;
			
			LOG.warn("io.digisic.remember-me.key not set; using a random key for this instance");
			byte[] keyBytes = new byte[32];
			new SecureRandom().nextBytes(keyBytes);
			return Base64.getUrlEncoder().withoutPadding().encodeToString(keyBytes);
		}
		
		@Override
        protected void configure(HttpSecurity http) throws Exception {
			
			Integer iMaxSessions = 1;
			
			try{iMaxSessions = Integer.parseInt(propMaxSessions);}
			catch (NumberFormatException nfe) {}
        	
        	LOG.info("Max Sessions: " + iMaxSessions);
        	
        	if (devAdminSurfacesPublic)
        		LOG.warn("io.digisic.dev.admin-surfaces-public=true: H2 console, Swagger and /manager are anonymous. Never enable outside local development.");
        	
        	// ADMIN_SURFACES and the CSRF exclusion only cover /h2-console; refuse to start with an unprotected relocated console
        	if (h2ConsoleEnabled && !"/h2-console".equals(h2ConsolePath))
        		throw new IllegalStateException("spring.h2.console.path must be /h2-console so the H2 console stays ADMIN-only");
        	
        	// The H2 console's own forms cannot carry the Spring Security CSRF token; access is still ADMIN-only
        	http.csrf().ignoringAntMatchers(Constants.URI_H2_CONSOLE);
        	
        	String rememberMeKey = resolveRememberMeKey(propRememberMeKey);
        	PersistentTokenBasedRememberMeServices rememberMe = new PersistentTokenBasedRememberMeServices(rememberMeKey, userSecurityService, rememberMeTokens);
        	rememberMe.setTokenValiditySeconds(propRememberMeValidity);
        	rememberMe.setUseSecureCookie(true);
        	
        	// Session timed out while a form was open: send the customer to sign in again instead of a bare 403
        	AntPathRequestMatcher logoutRequest = new AntPathRequestMatcher(Constants.URI_LOGOUT, "POST");
        	AccessDeniedHandlerImpl forbidden = new AccessDeniedHandlerImpl();
        	http.exceptionHandling().accessDeniedHandler((request, response, denied) -> {
        		boolean sessionTimedOut = denied instanceof MissingCsrfTokenException
        				&& request.getRequestedSessionId() != null && !request.isRequestedSessionIdValid();
        		if (sessionTimedOut && logoutRequest.matches(request)) {
        			// No session left to say who is signing out: revoke the tokens behind the remember-me cookie
        			rememberMe.logout(request, response, rememberMe.autoLogin(request, response));
        			response.sendRedirect(request.getContextPath() + Constants.URI_LOGOUT_SUCC);
        		}
        		else if (sessionTimedOut && !"XMLHttpRequest".equals(request.getHeader("X-Requested-With")))
        			response.sendRedirect(request.getContextPath() + Constants.URI_LOGIN);
        		else
        			forbidden.handle(request, response, denied);
        	});
        	
        	http.cors().disable()
				.authorizeRequests()
					.antMatchers(PUBLIC).permitAll()
					.antMatchers(ADMIN_SURFACES).access(devAdminSurfacesPublic ? "permitAll" : "hasRole('" + Patterns.ROLE_ADMIN + "')")
					.anyRequest().hasRole(Patterns.ROLE_USER)
					.and()
				.formLogin()
					.failureUrl(Constants.URI_LOGIN_ERR)
					.defaultSuccessUrl(Constants.URI_HOME)
					.loginPage(Constants.URI_LOGIN).permitAll()
					.and()
				.logout()
					.logoutRequestMatcher(logoutRequest)
					.logoutSuccessUrl(Constants.URI_LOGOUT_SUCC)
					.deleteCookies(Constants.COO_JSESSION_ID).permitAll()
					.and()
				.rememberMe()
					.key(rememberMeKey)
					.rememberMeServices(rememberMe)
					.and()
				.sessionManagement()
					.sessionCreationPolicy(SessionCreationPolicy.ALWAYS)
					.maximumSessions(iMaxSessions).maxSessionsPreventsLogin(false)
					.expiredSessionStrategy(event -> {
						// Evicted session: AJAX callers get 401 so the page reports failure; pages go to sign-in
						if ("XMLHttpRequest".equals(event.getRequest().getHeader("X-Requested-With")))
							event.getResponse().sendError(401);
						else
							new SimpleRedirectSessionInformationExpiredStrategy(Constants.URI_LOGIN).onExpiredSessionDetected(event);
					});
		
			// Plaintext requests (e.g. the 8080 connector) are redirected to HTTPS before any session or cookie is issued
			http.requiresChannel().anyRequest().requiresSecure();
			
			// Clickjacking protection; SAMEORIGIN still lets the H2 console render its own frames
			http.headers().frameOptions().sameOrigin();
        }
    }
	
	@Autowired
	public void configureGlobal(AuthenticationManagerBuilder auth) throws Exception {
		auth.userDetailsService(userSecurityService).passwordEncoder(encoder());
	}
}
