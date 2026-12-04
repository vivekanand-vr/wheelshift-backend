package com.wheelshiftpro.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.servers.Server;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * Configuration for Swagger/OpenAPI documentation.
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI wheelShiftOpenAPI() {
        Server server = new Server();
        server.setUrl("http://localhost:8080");
        server.setDescription("Development Server");

        Contact contact = new Contact();
        contact.setName("WheelShift Support");
        contact.setEmail("support@wheelshift.com");

        License license = new License()
                .name("Proprietary")
                .url("https://wheelshift.com/license");

        Info info = new Info()
                .title("WheelShift Pro API")
                .version("1.0.0")
                .description("RESTful API for WheelShift - Used Car Trading Management System. " +
                        "This API provides comprehensive endpoints for managing inventory, inspections, " +
                        "clients, employees, sales, reservations, and financial transactions.")
                .contact(contact)
                .license(license);

        return new OpenAPI()
                .info(info)
                .servers(List.of(server));
    }

    /**
     * Documents the global {@code sort} query parameter (handled by {@code SortParameterFilter}
     * and {@code PageRequests}) on every operation that takes a {@code page} parameter.
     */
    @Bean
    public OperationCustomizer sortParameterCustomizer() {
        return (operation, handlerMethod) -> {
            List<Parameter> params = operation.getParameters();
            if (params == null) {
                return operation;
            }
            boolean paged = params.stream().anyMatch(p -> "page".equals(p.getName()) && "query".equals(p.getIn()));
            boolean hasSort = params.stream().anyMatch(p -> "sort".equals(p.getName()));
            if (paged && !hasSort) {
                operation.addParametersItem(new Parameter()
                        .in("query")
                        .name("sort")
                        .required(false)
                        .description("Sort order as `field,asc|desc`. Repeat for multiple orders, "
                                + "e.g. `sort=year,desc&sort=sellingPrice,asc`. Defaults to the endpoint's natural order.")
                        .schema(new ArraySchema().items(new StringSchema()))
                        .explode(true));
            }
            return operation;
        };
    }
}
