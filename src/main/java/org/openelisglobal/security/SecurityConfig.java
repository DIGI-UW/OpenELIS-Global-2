package org.openelisglobal.security;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.ServletContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.UnrecoverableKeyException;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.apache.commons.validator.GenericValidator;
import org.jasypt.util.text.TextEncryptor;
import org.openelisglobal.analyzer.service.AnalyzerBridgePairingService;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.config.condition.ConditionalOnProperty;
import org.openelisglobal.fhir.security.FhirAuthenticationEntryPoint;
import org.openelisglobal.rolemodule.service.RoleModuleService;
import org.openelisglobal.security.KeystoreUtil.KeyCertPair;
import org.openelisglobal.security.login.BasicAuthFilter;
import org.openelisglobal.security.login.CustomAuthenticationFailureHandler;
import org.openelisglobal.security.login.CustomFormAuthenticationSuccessHandler;
import org.openelisglobal.security.login.CustomSSOAuthenticationSuccessHandler;
import org.openelisglobal.security.login.CustomUserDetailsService;
import org.openelisglobal.spring.util.SpringContext;
import org.opensaml.core.xml.XMLObject;
import org.opensaml.core.xml.schema.XSString;
import org.opensaml.saml.saml2.core.Assertion;
import org.opensaml.saml.saml2.core.Attribute;
import org.opensaml.saml.saml2.core.AttributeStatement;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.convert.converter.Converter;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.AuthenticatedPrincipal;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.ClientRegistrations;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.saml2.core.Saml2ResponseValidatorResult;
import org.springframework.security.saml2.core.Saml2X509Credential;
import org.springframework.security.saml2.core.Saml2X509Credential.Saml2X509CredentialType;
import org.springframework.security.saml2.provider.service.authentication.OpenSaml4AuthenticationProvider;
import org.springframework.security.saml2.provider.service.authentication.OpenSaml4AuthenticationProvider.AssertionToken;
import org.springframework.security.saml2.provider.service.authentication.OpenSaml4AuthenticationProvider.ResponseToken;
import org.springframework.security.saml2.provider.service.authentication.Saml2Authentication;
import org.springframework.security.saml2.provider.service.registration.InMemoryRelyingPartyRegistrationRepository;
import org.springframework.security.saml2.provider.service.registration.RelyingPartyRegistration;
import org.springframework.security.saml2.provider.service.registration.RelyingPartyRegistrationRepository;
import org.springframework.security.saml2.provider.service.registration.RelyingPartyRegistrations;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.logout.LogoutSuccessHandler;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.session.HttpSessionEventPublisher;
import org.springframework.security.web.session.InvalidSessionStrategy;
import org.springframework.security.web.session.SimpleRedirectInvalidSessionStrategy;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.accept.HeaderContentNegotiationStrategy;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.filter.CharacterEncodingFilter;
import org.springframework.web.multipart.support.MultipartFilter;

@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true)
@Configuration
public class SecurityConfig {

    // TODO should we move these to the properties files?
    // pages that have special security constraints
    public static final String[] OPEN_PAGES = { "/pluginServlet/**", "/ChangePasswordLogin",
            "/UpdateLoginChangePassword", "/health/**", "/rest/open-configuration-properties", "/docs/UserManual",
            "/rest/site-branding/**", "/rest/supportedlocales/active" };
    public static final String[] LOGIN_PAGES = { "/LoginPage", "/ValidateLogin", "/session" };

    public static final String[] AUTH_OPEN_PAGES = { "/Home", "/Dashboard", "/Logout", "/MasterListsPage",
            "/analyzer/runAction/**" };
    public static final String[] RESOURCE_PAGES = { "/fontawesome-free-5.13.1-web/**", "/select2/**", "/css/**",
            "/favicon/**", "/images/**", "/documentation/**", "/scripts/**", "/jsp/**" };
    // public static final String[] HTTP_BASIC_SERVLET_PAGES = {
    // "/pluginServlet/**",
    // "/importAnalyzer", "/fhir/**" };
    public static final String[] REST_CONTROLLERS = { "/Provider/**", "/rest/**" };
    static final String[] ANALYZER_INGRESS_PATHS = { "/rest/analyzer/events/ast", "/rest/analyzer/events/culture" };
    /**
     * Where the paired Analyzer Bridge delivers, authenticated by its certificate
     * alone.
     */
    public static final String[] BRIDGE_INGRESS_PATHS = { "/analyzer/fhir" };
    /**
     * Prebuilt module frontends served from the module JARs; authenticated session,
     * no module URL mapping.
     */
    public static final String[] MODULE_ASSET_PAGES = { "/modules/**" };

    private static final String CONTENT_SECURITY_POLICY = "default-src 'self'; script-src 'self' 'unsafe-inline' 'unsafe-eval';"
            + " connect-src 'self'; img-src 'self' data:; style-src 'self' 'unsafe-inline';"
            + " frame-src *.openlmis.org 'self'; object-src 'self';";

    private static final HeaderContentNegotiationStrategy HEADER_NEGOTIATION_STRATEGY = new HeaderContentNegotiationStrategy();

    /**
     * Returns {@code true} when the client's {@code Accept} header prefers
     * {@code text/html} over {@code application/json} with a non-zero quality
     * factor, treating wildcard or missing {@code Accept} headers as non-HTML.
     */
    public static boolean prefersHtml(HttpServletRequest request) {
        try {
            List<MediaType> acceptedTypes = HEADER_NEGOTIATION_STRATEGY
                    .resolveMediaTypes(new ServletWebRequest(request));
            double htmlQuality = effectiveQuality(acceptedTypes, MediaType.TEXT_HTML);
            double jsonQuality = effectiveQuality(acceptedTypes, MediaType.APPLICATION_JSON);
            return htmlQuality > 0.0 && htmlQuality > jsonQuality;
        } catch (HttpMediaTypeNotAcceptableException | IllegalArgumentException e) {
            return false;
        }
    }

    private static double effectiveQuality(List<MediaType> acceptedTypes, MediaType target) {
        int bestSpecificity = -1;
        double bestQuality = 0.0;
        for (MediaType accepted : acceptedTypes) {
            if (accepted.isWildcardType() || !accepted.isCompatibleWith(target)) {
                continue;
            }
            int specificity = accepted.isWildcardSubtype() ? 1 : 2;
            double quality = accepted.getQualityValue();
            if (specificity > bestSpecificity || (specificity == bestSpecificity && quality > bestQuality)) {
                bestSpecificity = specificity;
                bestQuality = quality;
            }
        }
        return bestQuality;
    }

    /**
     * FHIR paths answer an unauthenticated request with 401 and an OperationOutcome
     * instead of redirecting to the login page (FHIR guide Known Issue 32,
     * OGC-1405). The browser UI keeps its redirect: only these paths are matched.
     */
    static final RequestMatcher FHIR_PATHS = request -> {
        String uri = request.getRequestURI();
        if (uri == null) {
            return false;
        }
        String contextPath = request.getContextPath();
        String path = contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)
                ? uri.substring(contextPath.length())
                : uri;
        return path.equals("/fhir") || path.startsWith("/fhir/");
    };

    /**
     * An expired session on a FHIR path must not become a login redirect: the
     * client gets the same 401 an unauthenticated call gets. Every other path keeps
     * the redirect to the login page.
     */
    static InvalidSessionStrategy fhirAwareInvalidSessionStrategy() {
        SimpleRedirectInvalidSessionStrategy redirect = new SimpleRedirectInvalidSessionStrategy("/LoginPage");
        FhirAuthenticationEntryPoint unauthorized = new FhirAuthenticationEntryPoint();
        return (request, response) -> {
            if (FHIR_PATHS.matches(request)) {
                unauthorized.commence(request, response, null);
                return;
            }
            redirect.onInvalidSessionDetected(request, response);
        };
    }

    static void configureFhirAuthenticationEntryPoint(HttpSecurity http) throws Exception {
        http.exceptionHandling(exceptions -> exceptions
                .defaultAuthenticationEntryPointFor(new FhirAuthenticationEntryPoint(), FHIR_PATHS)
                .defaultAuthenticationEntryPointFor(new LoginUrlAuthenticationEntryPoint("/LoginPage"),
                        AnyRequestMatcher.INSTANCE));
    }

    static AccessDeniedHandler accessDeniedHandler() {
        return (request, response, accessDeniedException) -> {
            if (prefersHtml(request)) {
                response.sendRedirect(request.getContextPath() + "/Home?access=denied");
            } else {
                response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                response.setContentType("application/json");
                response.setCharacterEncoding("UTF-8");
                String message = (accessDeniedException instanceof org.springframework.security.web.csrf.CsrfException)
                        ? "CSRF token missing or invalid"
                        : "Access denied";
                response.getWriter().write("{ \"status\": 403, \"message\": \"" + message + "\" }");
            }
        };
    }

    @Value("${encryption.general.password:}")
    private String encryptionPassword;

    /**
     * The install's own key for database secrets; blank keeps
     * {@code encryption.general.password}.
     */
    @Value("${OE_ENCRYPTION_PASSWORD:}")
    private String installEncryptionPassword;

    @Autowired
    private UserDetailsService userDetailsService;

    @Autowired
    public void configureGlobalSecurity(AuthenticationManagerBuilder auth) throws Exception {
        auth.authenticationProvider(authenticationProvider());
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration authenticationConfiguration)
            throws Exception {
        return authenticationConfiguration.getAuthenticationManager();
    }

    @Bean
    @Order(0)
    public SecurityFilterChain analyzerBridgeSecurityFilterChain(HttpSecurity http,
            ObjectProvider<AnalyzerBridgePairingService> pairing) throws Exception {
        configureBridgeIngress(http, pairing);
        http.headers(headers -> headers.frameOptions().sameOrigin().contentSecurityPolicy(CONTENT_SECURITY_POLICY));
        return http.build();
    }

    static void configureBridgeIngress(HttpSecurity http, ObjectProvider<AnalyzerBridgePairingService> pairing)
            throws Exception {
        http.securityMatcher(BRIDGE_INGRESS_PATHS)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .securityContext(context -> context.securityContextRepository(new NullSecurityContextRepository()))
                .addFilterBefore(new AnalyzerBridgeCertificateFilter(pairing), AnonymousAuthenticationFilter.class)
                .authorizeHttpRequests(auth -> auth.anyRequest().hasRole(AnalyzerBridgeAuthenticationToken.ROLE))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .csrf(csrf -> csrf.disable()).requestCache(requestCache -> requestCache.disable());
    }

    @Bean
    @Order(1)
    public SecurityFilterChain analyzerIngressSecurityFilterChain(HttpSecurity http) throws Exception {
        configureAnalyzerIngress(http);
        http.headers(headers -> headers.frameOptions().sameOrigin().contentSecurityPolicy(CONTENT_SECURITY_POLICY));
        return http.build();
    }

    static void configureAnalyzerIngress(HttpSecurity http) throws Exception {
        http.securityMatcher(ANALYZER_INGRESS_PATHS)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().hasRole("ANALYSER_IMPORT"))
                .httpBasic(Customizer.withDefaults()).csrf(csrf -> csrf.disable())
                .requestCache(requestCache -> requestCache.disable());
    }

    /**
     * Refuses script-bearing markup in request fields (see {@link SecurityFilter}).
     * It runs after authorization, once this chain's character encoding and
     * multipart filters have run, so fields are decoded the way the controllers
     * read them. The analyzer ingress chains above do not get it: they carry raw
     * instrument messages.
     */
    static void refuseMarkupInFields(HttpSecurity http) {
        http.addFilterAfter(new SecurityFilter(), AuthorizationFilter.class);
    }

    @Bean
    @Order(2)
    @ConditionalOnProperty(property = "org.itech.login.basic", havingValue = "true", matchIfMissing = true)
    public SecurityFilterChain httpBasicServletFilterChain(HttpSecurity http) throws Exception {
        http.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED));
        http.securityContext(securityContext -> securityContext.requireExplicitSave(false));
        CharacterEncodingFilter filter = new CharacterEncodingFilter();
        filter.setEncoding("UTF-8");
        filter.setForceEncoding(true);
        http.addFilterBefore(filter, CsrfFilter.class);
        MultipartFilter multipartFilter = new MultipartFilter();
        multipartFilter.setServletContext(SpringContext.getBean(ServletContext.class));
        http.addFilterBefore(multipartFilter, CsrfFilter.class);
        refuseMarkupInFields(http);
        // for all requests going to a http basic page, use this security configuration
        http.securityMatcher(new BasicAuthRequestedMatcher())
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                // ensure they are authenticated
                // ensure they authenticate with http basic
                .httpBasic(Customizer.withDefaults())
                // disable csrf as it is not needed for httpBasic
                .csrf(csrf -> csrf.disable()) //

                .addFilterAt(SpringContext.getBean(BasicAuthFilter.class), BasicAuthenticationFilter.class)
                // add security headers
                .headers(headers -> headers.frameOptions().sameOrigin().contentSecurityPolicy(CONTENT_SECURITY_POLICY));
        return http.build();
    }

    @Bean
    @Order(3)
    public SecurityFilterChain openSecurityFilterChain(HttpSecurity http) throws Exception {
        CharacterEncodingFilter filter = new CharacterEncodingFilter();
        filter.setEncoding("UTF-8");
        filter.setForceEncoding(true);
        http.addFilterBefore(filter, CsrfFilter.class);
        MultipartFilter multipartFilter = new MultipartFilter();
        multipartFilter.setServletContext(SpringContext.getBean(ServletContext.class));
        http.addFilterBefore(multipartFilter, CsrfFilter.class);
        refuseMarkupInFields(http);

        // for all requests going to open pages, use this security configuration
        http.securityMatcher(OPEN_PAGES)
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.FORWARD, DispatcherType.INCLUDE, DispatcherType.ERROR)
                        .permitAll().anyRequest().permitAll())
                // CSRF disabled — open pages allow unauthenticated access (no session to
                // protect)
                .csrf(csrf -> csrf.disable())
                .headers(headers -> headers.frameOptions().sameOrigin().contentSecurityPolicy(CONTENT_SECURITY_POLICY));
        return http.build();
    }

    @Value("${org.itech.login.saml.registrationId:keycloak}")
    private String registrationId;

    @Value("${org.itech.login.saml.entityId:OpenELIS-Global_saml}")
    private String entityId;

    @Value("${server.ssl.key-store}")
    private Resource keyStore;

    @Value("${server.ssl.key-store-password}")
    private String keyStorePassword;

    @Value("${org.itech.login.saml.metadatalocation:}")
    private String metadata;

    @Value("${org.itech.login.saml.idpEntityId:}")
    private String idpEntityId;

    @Value("${org.itech.login.saml.webSSOEndpoint:}")
    private String webSSOEndpoint;

    @Value("${org.itech.login.saml.idpVerificationCertificateLocation:/run/secrets/samlIDP.crt}")
    private String idpVerificationCertificateLocation;

    @Bean("samlRelyingPartyRegistrationRepository")
    @ConditionalOnProperty(property = "org.itech.login.saml", havingValue = "true")
    public RelyingPartyRegistrationRepository relyingPartyRegistrationRepository() {
        RelyingPartyRegistration relyingPartyRegistration;
        final String acsUrlTemplate = "{baseUrl}/login/saml2/sso/{registrationId}";

        KeyCertPair keyCert;
        try {
            KeyStore keystore = KeystoreUtil.readKeyStoreFile(keyStore, keyStorePassword.toCharArray());
            keyCert = KeystoreUtil.getKeyCertFromKeystore(keystore, keyStorePassword.toCharArray());
        } catch (UnrecoverableKeyException | CertificateException | NoSuchAlgorithmException | KeyStoreException
                | IOException e) {
            throw new LIMSRuntimeException(e);
        }
        Saml2X509Credential credential = Saml2X509Credential.signing(keyCert.getKey(),
                (X509Certificate) keyCert.getCert());
        if (GenericValidator.isBlankOrNull(metadata)) {
            Saml2X509Credential idpVerificationCertificate;
            try (InputStream pub = new FileInputStream(new File(idpVerificationCertificateLocation))) {
                X509Certificate c = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(pub);
                idpVerificationCertificate = new Saml2X509Credential(c, Saml2X509CredentialType.VERIFICATION);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            relyingPartyRegistration = RelyingPartyRegistration.withRegistrationId(registrationId) //
                    .assertionConsumerServiceLocation(acsUrlTemplate) //
                    .signingX509Credentials(e -> e.add(credential)) //
                    .assertingPartyDetails(config -> config.entityId(idpEntityId) //
                            .singleSignOnServiceLocation(webSSOEndpoint) //
                            .singleLogoutServiceLocation(webSSOEndpoint) //
                            .wantAuthnRequestsSigned(true) //
                            .verificationX509Credentials(c -> c.add(idpVerificationCertificate))) //
                    .entityId(entityId) //
                    .build();
        } else {
            relyingPartyRegistration = RelyingPartyRegistrations.fromMetadataLocation(metadata) //
                    .registrationId(registrationId) //
                    .assertionConsumerServiceLocation(acsUrlTemplate) //
                    .signingX509Credentials(e -> e.add(credential)) //
                    .entityId(entityId) //
                    .build();
        }

        // SAML configuration
        // Mapping this application to one or more Identity Providers
        return new InMemoryRelyingPartyRegistrationRepository(relyingPartyRegistration);
    }

    @Bean("samlAuthenticationSuccessHandler")
    @ConditionalOnProperty(property = "org.itech.login.saml", havingValue = "true")
    public AuthenticationSuccessHandler customSamlAuthenticationSuccessHandler() {
        return new CustomSSOAuthenticationSuccessHandler();
    }

    @Bean("samlAuthenticationFailureHandler")
    @ConditionalOnProperty(property = "org.itech.login.saml", havingValue = "true")
    public AuthenticationFailureHandler customSamlAuthenticationFailureHandler() {
        return new CustomAuthenticationFailureHandler();
    }

    @Bean
    @Order(4)
    @ConditionalOnProperty(property = "org.itech.login.saml", havingValue = "true")
    public SecurityFilterChain samlSecurityFilterChain(HttpSecurity http) throws Exception {
        CharacterEncodingFilter filter = new CharacterEncodingFilter();
        filter.setEncoding("UTF-8");
        filter.setForceEncoding(true);
        http.addFilterBefore(filter, CsrfFilter.class);
        MultipartFilter multipartFilter = new MultipartFilter();
        multipartFilter.setServletContext(SpringContext.getBean(ServletContext.class));
        http.addFilterBefore(multipartFilter, CsrfFilter.class);
        refuseMarkupInFields(http);
        OpenSaml4AuthenticationProvider authenticationProvider = new OpenSaml4AuthenticationProvider();
        Converter<ResponseToken, Saml2Authentication> delegate = OpenSaml4AuthenticationProvider
                .createDefaultResponseAuthenticationConverter();
        authenticationProvider.setAssertionValidator(OpenSaml4AuthenticationProvider.createDefaultAssertionValidator());
        authenticationProvider.setResponseAuthenticationConverter(responseToken -> {

            Saml2Authentication authentication = delegate.convert(responseToken);
            Assertion assertion = responseToken.getResponse().getAssertions().get(0);
            AuthenticatedPrincipal principal = (AuthenticatedPrincipal) authentication.getPrincipal();
            Set<String> samlRoleNames = new LinkedHashSet<>();
            Collection<GrantedAuthority> authorities = new KeycloakAuthoritiesExtractor().convert(assertion,
                    samlRoleNames);
            // Permission authorities derive from the same DB grants as form
            // login (CustomUserDetailsService) so hasAuthority('qa.view.x') gates
            // admit SSO users too. Bean fetched lazily — this converter only runs
            // per SAML login, after the data layer is up.
            for (String permission : SpringContext.getBean(RoleModuleService.class)
                    .getPermittedModuleNames(samlRoleNames)) {
                authorities.add(new SimpleGrantedAuthority(permission));
            }

            return new Saml2Authentication(principal, authentication.getSaml2Response(), authorities);
        });
        Converter<AssertionToken, Saml2ResponseValidatorResult> validator = OpenSaml4AuthenticationProvider
                .createDefaultAssertionValidator();
        authenticationProvider.setAssertionValidator(validator);
        http.securityMatcher(new SamlRequestedMatcher())
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                .saml2Login(saml2 -> saml2.failureHandler(customSamlAuthenticationFailureHandler())
                        .successHandler(customSamlAuthenticationSuccessHandler())
                        .relyingPartyRegistrationRepository(relyingPartyRegistrationRepository()))
                .saml2Logout(saml2 -> saml2.logoutUrl("/Logout")
                        .logoutRequest(request -> request.logoutUrl("/logout/saml2/slo"))
                        .logoutResponse(response -> response.logoutUrl("/logout/saml2/slo")))
                .csrf(csrf -> csrf.ignoringRequestMatchers("/logout/saml2/slo/**"))
                .authenticationManager(new ProviderManager(authenticationProvider))

        ;
        return http.build();
    }

    @Value("${org.itech.login.oauth.config:}")
    private String config;

    @Value("${org.itech.login.oauth.clientID:OpenELIS-Global_oauth}")

    private String clientID;

    @Value("${org.itech.login.oauth.clientSecret:}")
    private String clientSecret;

    private ClientRegistration clientRegistrationFromConfig(String config) {
        return ClientRegistrations.fromOidcIssuerLocation(config).clientId(clientID).clientSecret(clientSecret).build();
    }

    @Bean("oauthClientRegistrationRepository")
    @ConditionalOnProperty(property = "org.itech.login.oauth", havingValue = "true")
    public ClientRegistrationRepository clientRegistrationRepository() {
        List<ClientRegistration> registrations = new ArrayList<>();

        if (!GenericValidator.isBlankOrNull(config)) {
            registrations.add(clientRegistrationFromConfig(config));
        }
        return new InMemoryClientRegistrationRepository(registrations);
    }

    @Bean
    @Order(5)
    @ConditionalOnProperty(property = "org.itech.login.oauth", havingValue = "true")
    public SecurityFilterChain openidSecurityFilterChain(HttpSecurity http) throws Exception {
        CharacterEncodingFilter filter = new CharacterEncodingFilter();
        filter.setEncoding("UTF-8");
        filter.setForceEncoding(true);
        http.addFilterBefore(filter, CsrfFilter.class);
        MultipartFilter multipartFilter = new MultipartFilter();
        multipartFilter.setServletContext(SpringContext.getBean(ServletContext.class));
        http.addFilterBefore(multipartFilter, CsrfFilter.class);
        refuseMarkupInFields(http);
        // for all requests going to a http basic page, use this security configuration
        http.securityMatcher(new OAuthRequestedMatcher())
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                .oauth2Login(oAuth -> oAuth.clientRegistrationRepository(clientRegistrationRepository())
                        .authorizedClientService(authorizedClientService())
                        .failureHandler(customOAuthAuthenticationFailureHandler())
                        .successHandler(customOAuthAuthenticationSuccessHandler())) //
                .logout(logout -> logout.logoutSuccessHandler(oidcLogoutSuccessHandler()))
                // add security headers
                .headers(headers -> headers.frameOptions().sameOrigin().contentSecurityPolicy(CONTENT_SECURITY_POLICY));
        return http.build();
    }

    private LogoutSuccessHandler oidcLogoutSuccessHandler() {
        OidcClientInitiatedLogoutSuccessHandler oidcLogoutSuccessHandler = new OidcClientInitiatedLogoutSuccessHandler(
                clientRegistrationRepository());
        return oidcLogoutSuccessHandler;
    }

    @Bean
    @ConditionalOnProperty(property = "org.itech.login.oauth", havingValue = "true")
    public OAuth2AuthorizedClientService authorizedClientService() {
        return new InMemoryOAuth2AuthorizedClientService(clientRegistrationRepository());
    }

    @Bean("oauthAuthenticationSuccessHandler")
    @ConditionalOnProperty(property = "org.itech.login.oauth", havingValue = "true")
    public AuthenticationSuccessHandler customOAuthAuthenticationSuccessHandler() {
        return new CustomFormAuthenticationSuccessHandler();
    }

    @Bean("oauthAuthenticationFailureHandler")
    @ConditionalOnProperty(property = "org.itech.login.oauth", havingValue = "true")
    public AuthenticationFailureHandler customOAuthAuthenticationFailureHandler() {
        return new CustomAuthenticationFailureHandler();
    }

    @Bean
    @ConditionalOnProperty(property = "org.itech.login.form", havingValue = "true", matchIfMissing = true)
    @Order(Ordered.LOWEST_PRECEDENCE)
    public SecurityFilterChain defaultSecurityConfigurationFilterChain(HttpSecurity http) throws Exception {
        CharacterEncodingFilter filter = new CharacterEncodingFilter();
        filter.setEncoding("UTF-8");
        filter.setForceEncoding(true);
        http.addFilterBefore(filter, CsrfFilter.class);
        MultipartFilter multipartFilter = new MultipartFilter();
        multipartFilter.setServletContext(SpringContext.getBean(ServletContext.class));
        http.addFilterBefore(multipartFilter, CsrfFilter.class);
        refuseMarkupInFields(http);
        http.authorizeHttpRequests(auth -> auth
                // allow all users to access these pages no matter authentication status
                .dispatcherTypeMatchers(DispatcherType.FORWARD, DispatcherType.INCLUDE, DispatcherType.ERROR)
                .permitAll().requestMatchers(LOGIN_PAGES).permitAll().requestMatchers(RESOURCE_PAGES).permitAll()
                // ensure all other requests are authenticated
                .anyRequest().authenticated()

        )
                // setup login redirection and logic
                .formLogin(formLogin -> formLogin.loginPage("/LoginPage").loginProcessingUrl("/ValidateLogin")
                        .usernameParameter("loginName").passwordParameter("password")
                        .failureHandler(customAuthenticationFailureHandler())
                        .successHandler(customAuthenticationSuccessHandler()))
                // setup logout
                .logout(logout -> logout.logoutUrl("/Logout").logoutSuccessUrl("/LoginPage")
                        .invalidateHttpSession(true))
                .sessionManagement(sessionManagement -> sessionManagement
                        .invalidSessionStrategy(fhirAwareInvalidSessionStrategy()).sessionFixation().migrateSession())
                .csrf(csrf -> csrf.ignoringRequestMatchers("/ValidateLogin"))
                .exceptionHandling(
                        ex -> ex.defaultAuthenticationEntryPointFor(new FhirAuthenticationEntryPoint(), FHIR_PATHS)
                                .defaultAuthenticationEntryPointFor(new LoginUrlAuthenticationEntryPoint("/LoginPage"),
                                        AnyRequestMatcher.INSTANCE)
                                .accessDeniedHandler(accessDeniedHandler()))
                // add security headers
                .headers(headers -> headers.frameOptions().sameOrigin().contentSecurityPolicy(CONTENT_SECURITY_POLICY));
        return http.build();
    }

    @Bean
    public AuthenticationFailureHandler customAuthenticationFailureHandler() {
        return new CustomAuthenticationFailureHandler();
    }

    @Bean
    @Primary
    public AuthenticationSuccessHandler customAuthenticationSuccessHandler() {
        return new CustomFormAuthenticationSuccessHandler();
    }

    // @Bean
    // public static UserDetailsService allowAllUserDetailsService() {
    // return new UserDetailsService() {
    // @Override
    // public UserDetails loadUserByUsername(String username) {
    // return new User("falseIdol", "", new ArrayList<>());
    // }
    // };
    // }

    // @Bean
    // @ConditionalOnProperty(property = "org.itech.authProvider.useADLDAP",
    // havingValue = "true")
    // public AuthenticationProvider activeDirectoryLdapAuthenticationProvider() {
    // LdapAuthenticationProvider adProvider = new LdapAuthenticationProvider(new
    // LdapAuthenticator()
    //
    // return adProvider;
    // }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider authenticationProvider = new DaoAuthenticationProvider();
        authenticationProvider.setUserDetailsService(userDetailsService);
        authenticationProvider.setPasswordEncoder(passwordEncoder());
        return authenticationProvider;
    }

    @Bean
    public HttpSessionEventPublisher httpSessionEventPublisher() {
        return new HttpSessionEventPublisher();
    }

    @Bean
    public TextEncryptor textEncryptor() {
        return GeneralTextEncryptor.of(installEncryptionPassword, encryptionPassword);
    }

    // @Bean
    // public AuthenticationEventPublisher authenticationEventPublisher
    // (ApplicationEventPublisher applicationEventPublisher) {
    // return new DefaultAuthenticationEventPublisher(applicationEventPublisher);
    // }

    private static class OAuthRequestedMatcher implements RequestMatcher {
        @Override
        public boolean matches(HttpServletRequest request) {
            String auth = request.getHeader("Authorization");
            boolean haveOauth2Token = (auth != null) && auth.startsWith("Bearer");
            boolean useOauth = haveOauth2Token || "true".equals(request.getParameter("useOAUTH"))
                    || request.getRequestURI().contains("oauth");
            return useOauth;
        }
    }

    private static class SamlRequestedMatcher implements RequestMatcher {
        @Override
        public boolean matches(HttpServletRequest request) {
            String auth = request.getHeader("Authorization");
            boolean useSAML = (auth != null) && auth.startsWith("SAML")
                    || "true".equals(request.getParameter("useSAML")) || request.getRequestURI().contains("saml2");
            return useSAML;
        }
    }

    private static class BasicAuthRequestedMatcher implements RequestMatcher {
        @Override
        public boolean matches(HttpServletRequest request) {
            String auth = request.getHeader("Authorization");
            boolean haveBasicAuth = (auth != null) && auth.startsWith("Basic");
            return haveBasicAuth;
        }
    }

    private static class KeycloakAuthoritiesExtractor {

        private static final String OEG_PREFIX = "oeg-";

        /*
         * Reads the `Role` SAML attribute (saml-role-list-mapper in Keycloak) and emits
         * two parallel authority shapes for each role value:
         *
         * 1) The original Keycloak string (e.g. "oeg-Results-AllLabUnits"). This is
         * what LoginPageController.setLabunitRolesForExistingUserFromGrantedAuthorities
         * splits on `-` to recover (role, labUnit) pairs for the /session response.
         *
         * 2) A normalized "ROLE_*" string (e.g. "ROLE_RESULTS") derived from the role
         * name component only — the lab-unit suffix is dropped so SSO matches what form
         * login produces (CustomUserDetailsService.addAuthoritiesForRole). This makes
         * method-level checks like @PreAuthorize("hasRole('ADMIN')") work for SSO
         * users.
         *
         * The bare role names are also collected into roleNamesOut so the caller can
         * derive qa.* permission authorities from the same DB grants as form login.
         */
        public Collection<GrantedAuthority> convert(Assertion assertion, Set<String> roleNamesOut) {
            Set<String> authorityNames = new LinkedHashSet<>();
            for (AttributeStatement statement : assertion.getAttributeStatements()) {
                for (Attribute attr : statement.getAttributes()) {
                    if (!"Role".equals(attr.getName())) {
                        continue;
                    }
                    for (XMLObject attributeValue : attr.getAttributeValues()) {
                        String value = ((XSString) attributeValue).getValue();
                        if (value == null || !value.startsWith(OEG_PREFIX)) {
                            continue;
                        }
                        authorityNames.add(value);
                        String stripped = value.substring(OEG_PREFIX.length()).trim();
                        int dash = stripped.indexOf('-');
                        String roleName = (dash >= 0) ? stripped.substring(0, dash).trim() : stripped;
                        CustomUserDetailsService.addAuthoritiesForRole(roleName, authorityNames);
                        if (!roleName.isEmpty()) {
                            roleNamesOut.add(roleName);
                        }
                    }
                }
            }
            List<GrantedAuthority> authorities = new ArrayList<>(authorityNames.size());
            for (String name : authorityNames) {
                authorities.add(new SimpleGrantedAuthority(name));
            }
            return authorities;
        }
    }
}
