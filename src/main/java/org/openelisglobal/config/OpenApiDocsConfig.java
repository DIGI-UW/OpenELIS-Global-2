package org.openelisglobal.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.openelisglobal.config.condition.ConditionalOnProperty;
import org.springdoc.core.configuration.SpringDocConfiguration;
import org.springdoc.core.models.GroupedOpenApi;
import org.springdoc.core.properties.SpringDocConfigProperties;
import org.springdoc.core.properties.SwaggerUiConfigProperties;
import org.springdoc.core.properties.SwaggerUiOAuthProperties;
import org.springdoc.core.utils.Constants;
import org.springdoc.webmvc.core.configuration.MultipleOpenApiSupportConfiguration;
import org.springdoc.webmvc.core.configuration.SpringDocWebMvcConfiguration;
import org.springdoc.webmvc.ui.SwaggerConfig;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.web.WebProperties;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.http.converter.ByteArrayHttpMessageConverter;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;

/**
 * Internal OpenAPI (Swagger) documentation for existing REST endpoints (#2458).
 *
 * <p>
 * Off unless {@code org.openelisglobal.apidocs.enabled=true}. Documentation
 * only: no controller, security or API behaviour changes. Access stays behind
 * normal login, and ModuleAuthenticationInterceptor admits only admins to these
 * unmapped paths.
 *
 * <p>
 * The app is not Spring Boot, so springdoc's configuration classes are imported
 * explicitly. Never add @EnableAutoConfiguration.
 */
@Configuration
@ConditionalOnProperty(property = "org.openelisglobal.apidocs.enabled", havingValue = "true")
@Import({ SpringDocConfiguration.class, SpringDocConfigProperties.class, SpringDocWebMvcConfiguration.class,
        MultipleOpenApiSupportConfiguration.class, SwaggerConfig.class, SwaggerUiConfigProperties.class,
        SwaggerUiOAuthProperties.class, JacksonAutoConfiguration.class })
public class OpenApiDocsConfig {

    public static final String PROVIDER_GROUP = "provider";
    /**
     * Proof-of-concept module: every Provider REST controller
     * (ProviderRestController, ProviderMenuRestController,
     * ProviderTitleAdminRestController).
     */
    public static final String PROVIDER_REST_PACKAGE = "org.openelisglobal.provider.controller.rest";

    @Bean
    public OpenAPI openElisOpenApi() {
        return new OpenAPI().info(new Info().title("OpenELIS Global REST API (internal)")
                .description("Developer documentation. Admin only, dev/test only."));
    }

    // SwaggerConfig needs WebProperties and WebMvcProperties; in Boot,
    // auto-configuration provides them.
    @Bean
    public WebProperties webProperties() {
        return new WebProperties();
    }

    @Bean
    public WebMvcProperties webMvcProperties() {
        return new WebMvcProperties();
    }

    /**
     * springdoc returns the spec as byte[]. AppConfig puts the app's Jackson
     * converter first, which would write that byte[] as a base64 string. This adds
     * a byte[] converter in front that only acts on the api-docs paths, so every
     * other endpoint keeps the app's converter order.
     */
    @Bean
    public static BeanPostProcessor apiDocsByteArrayConverterRegistrar() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessBeforeInitialization(Object bean, String beanName) {
                if (bean instanceof RequestMappingHandlerAdapter adapter) {
                    adapter.getMessageConverters().add(0, new ApiDocsByteArrayConverter());
                }
                return bean;
            }
        };
    }

    /**
     * Without this, the ungrouped /v3/api-docs documents every endpoint in the app.
     * springdoc applies the global packages-to-scan to every spec, so this limits
     * it to the documented modules. It runs after Boot's properties binder (brought
     * in with JacksonAutoConfiguration), so it overrides any
     * springdoc.packages-to-scan property. The global list also overrides each
     * group's own packagesToScan, which is why every group also has a package
     * method filter (see ProviderGroupConfig). When adding a module, add its
     * package to this list too.
     */
    @Bean
    public static BeanPostProcessor springDocPackagesToScanLimiter() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessBeforeInitialization(Object bean, String beanName) {
                if (bean instanceof SpringDocConfigProperties properties) {
                    properties.setPackagesToScan(List.of(PROVIDER_REST_PACKAGE));
                }
                return bean;
            }
        };
    }

    /**
     * The group lives in a member class because Spring registers member classes
     * before @Import classes. MultipleOpenApiSupportConfiguration (which serves
     * /v3/api-docs/{group}) is @ConditionalOnBean(GroupedOpenApi), so the group
     * bean must already exist when that condition runs.
     *
     * <p>
     * The method filter keeps the group to its own package. springdoc ignores a
     * group's packagesToScan while the global list (springDocPackagesToScanLimiter)
     * is set, so without the filter every group would show every module in that
     * list.
     */
    @Configuration
    @ConditionalOnProperty(property = "org.openelisglobal.apidocs.enabled", havingValue = "true")
    public static class ProviderGroupConfig {

        @Bean
        public GroupedOpenApi providerApi() {
            return moduleGroup(PROVIDER_GROUP, PROVIDER_REST_PACKAGE);
        }

        static GroupedOpenApi moduleGroup(String group, String restPackage) {
            return GroupedOpenApi.builder().group(group).packagesToScan(restPackage)
                    .addOpenApiMethodFilter(method -> method.getDeclaringClass().getPackageName().equals(restPackage))
                    .build();
        }
    }

    /** Writes byte[] bodies raw, but only for requests under the api-docs path. */
    static class ApiDocsByteArrayConverter extends ByteArrayHttpMessageConverter {

        @Override
        public boolean canRead(Class<?> clazz, MediaType mediaType) {
            return false;
        }

        @Override
        public boolean canWrite(Class<?> clazz, MediaType mediaType) {
            return isApiDocsRequest() && super.canWrite(clazz, mediaType);
        }

        private static boolean isApiDocsRequest() {
            RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
            if (!(attributes instanceof ServletRequestAttributes servletAttributes)) {
                return false;
            }
            HttpServletRequest request = servletAttributes.getRequest();
            String path = request.getRequestURI().substring(request.getContextPath().length());
            return path.startsWith(Constants.DEFAULT_API_DOCS_URL);
        }
    }
}
