package io.github.mohsammarraie.busmanagement.shared.api;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MapSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class OpenApiConfiguration {
    @Bean
    OpenAPI applicationApi() {
        return new OpenAPI().info(new Info().title("Bus Management System API").version("v1")
                .description("Sign in through the normal application first. Management endpoints and these documentation pages "
                        + "require ADMIN. Driver endpoints require DRIVER and passenger tracking requires PASSENGER. "
                        + "The browser sends its HttpOnly session cookie automatically; no Bearer token "
                        + "or Swagger Authorize entry is needed. GET /api/auth/csrf refreshes the readable XSRF-TOKEN "
                        + "cookie; Swagger UI copies it into X-XSRF-TOKEN for writes. The JSON token is masked for forms."))
                .servers(List.of(new Server().url("/")))
                .components(new Components()
                        .addSecuritySchemes("sessionCookie", new SecurityScheme().type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.COOKIE).name("JSESSIONID")
                                .description("Existing browser application session; login via /api/auth/login. Do not paste a token here."))
                        .addSecuritySchemes("mobileBearer", new SecurityScheme().type(SecurityScheme.Type.HTTP)
                                .scheme("bearer").bearerFormat("JWT")
                                .description("Keycloak access token for the mobile client."))
                        .addSecuritySchemes("csrfHeader", new SecurityScheme().type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.HEADER).name("X-XSRF-TOKEN")
                                .description("Raw XSRF-TOKEN cookie, automatically sent by Swagger UI; refresh via GET /api/auth/csrf.")));
    }

    @Bean
    OpenApiCustomizer managementApiContract() {
        return api -> {
            // Jakarta Pattern uses Java-only flags. Document that rule in prose rather than emit invalid JSON Schema regex.
            for (String name : List.of("CreateBusRequest", "UpdateBusRequest")) {
                Schema<?> request = api.getComponents().getSchemas().get(name);
                if (request == null || request.getProperties() == null) continue;
                Schema<?> registration = request.getProperties().get("registrationNumber");
                if (registration != null) {
                    registration.setPattern(null);
                    registration.setMinLength(1);
                }
            }
            Schema<?> localized = api.getComponents().getSchemas().get("LocalizedText");
            if (localized != null && localized.getProperties() != null) {
                localized.getProperties().values().forEach(text -> {
                    text.setPattern(null);
                    text.setMinLength(1);
                });
            }
            // Add this schema alongside its references, after springdoc's unused-model pruning.
            api.getComponents().addSchemas("ApiProblem", new ObjectSchema()
                    .addProperty("type", new StringSchema().example("about:blank"))
                    .addProperty("title", new StringSchema())
                    .addProperty("status", new IntegerSchema().example(400))
                    .addProperty("detail", new StringSchema())
                    .addProperty("instance", new StringSchema())
                    .addProperty("code", new StringSchema().description("Stable application error code"))
                    .addProperty("fields", new MapSchema().description("Field names mapped to validation codes")
                            .additionalProperties(new ArraySchema().items(new StringSchema()))));
            api.getPaths().forEach((path, item) -> {
                String resource = switch (path) {
                    case "/api/v1/buses", "/api/v1/buses/{id}" -> "BUS";
                    case "/api/v1/routes", "/api/v1/routes/{id}" -> "ROUTE";
                    case "/api/v1/stops", "/api/v1/stops/{id}" -> "STOP";
                    case "/api/v1/schedules", "/api/v1/schedules/{id}" -> "SCHEDULE";
                    case "/api/v1/schedule-assignments", "/api/v1/schedule-assignments/{id}",
                            "/api/v1/schedule-assignments/{id}/driver" -> "ASSIGNMENT";
                    case "/api/v1/drivers" -> "DRIVER_DIRECTORY";
                    case "/api/v1/reports/trips" -> "TRIP_REPORT";
                    case "/api/v1/driver/trips/{id}/locations" -> "LOCATION_UPLOAD";
                    case "/api/v1/passenger/trips", "/api/v1/passenger/trips/{id}/locations/latest" -> "PASSENGER_TRACKING";
                    case "/api/v1/driver/profile", "/api/v1/driver/assignments", "/api/v1/driver/assignments/{id}",
                            "/api/v1/driver/assignments/{id}/trips", "/api/v1/driver/trips", "/api/v1/driver/trips/{id}",
                            "/api/v1/driver/trips/{id}/complete", "/api/v1/driver/trips/{id}/cancel" -> "DRIVER_TRIP";
                    default -> null;
                };
                if (resource == null) return;
                String role = switch (resource) {
                    case "DRIVER_TRIP", "LOCATION_UPLOAD" -> "DRIVER";
                    case "PASSENGER_TRACKING" -> "PASSENGER";
                    default -> "ADMIN";
                };
                item.readOperationsMap().forEach((method, operation) -> {
                    operation.getResponses()
                            .addApiResponse("400", problem("INVALID_REQUEST or VALIDATION_FAILED (see fields)"
                                    + (resource.equals("ROUTE") ? "; ROUTE_STOPS_INVALID for duplicate/missing stops" : "")
                                    + (resource.equals("LOCATION_UPLOAD") ? "; LOCATION_TIMESTAMP_INVALID" : "")))
                            .addApiResponse("401", problem("AUTHENTICATION_REQUIRED"))
                            .addApiResponse("403", problem("ACCESS_DENIED. Requires "
                                    + role
                                    + ". Writes also require a valid CSRF token."));
                    SecurityRequirement security = new SecurityRequirement().addList("sessionCookie");
                    boolean scheduleWrite = resource.equals("SCHEDULE") && method != PathItem.HttpMethod.GET;
                    boolean assignmentWrite = resource.equals("ASSIGNMENT") && method != PathItem.HttpMethod.GET;
                    if (path.contains("{id}") || scheduleWrite || assignmentWrite) {
                        operation.getResponses().addApiResponse("404", problem("Requested record or referenced resource was not found"));
                    }
                    if (method != PathItem.HttpMethod.GET) {
                        security.addList("csrfHeader");
                        String unique = resource.equals("BUS") ? "BUS_REGISTRATION_CONFLICT"
                                : resource.equals("ROUTE") ? "ROUTE_CODE_CONFLICT" : null;
                        String conflicts = switch (method) {
                            case POST -> unique;
                            case PUT -> (unique == null ? "" : unique + " or ") + resource + "_VERSION_CONFLICT";
                            case DELETE -> resource + "_VERSION_CONFLICT or " + resource + "_IN_USE";
                            default -> null;
                        };
                        if (scheduleWrite) conflicts = "SCHEDULE_VERSION_CONFLICT, SCHEDULE_IN_USE or ROUTE_INACTIVE";
                        if (assignmentWrite) {
                            conflicts = path.endsWith("/driver") ? "ASSIGNMENT_VERSION_CONFLICT or ASSIGNMENT_IN_USE"
                                    : "ASSIGNMENT_VERSION_CONFLICT, ASSIGNMENT_IN_USE, SCHEDULE_DATE_CONFLICT, "
                                      + "BUS_ASSIGNMENT_CONFLICT or inactive bus, route or schedule";
                        }
                        if (resource.equals("DRIVER_TRIP")) {
                            conflicts = path.endsWith("/trips") ? "TRIP_OUTSIDE_START_WINDOW, ACTIVE_TRIP_CONFLICT, "
                                    + "or inactive bus, route or schedule"
                                    : path.endsWith("/profile") ? null : "TRIP_STATE_CONFLICT";
                        }
                        if (resource.equals("LOCATION_UPLOAD")) {
                            conflicts = "LOCATION_OUT_OF_ORDER, LOCATION_SAMPLE_CONFLICT or LOCATION_TRIP_ENDED";
                            operation.getResponses().addApiResponse("429", problem("LOCATION_RATE_LIMITED")
                                    .addHeaderObject("Retry-After", new io.swagger.v3.oas.models.headers.Header()
                                            .description("Seconds before retrying").schema(new IntegerSchema())));
                        }
                        if (conflicts != null) operation.getResponses().addApiResponse("409", problem(conflicts));
                    }
                    operation.setSecurity(List.of(security));
                    if (path.equals("/api/v1/passenger/trips") && method == PathItem.HttpMethod.GET) {
                        operation.setSecurity(List.of(security, new SecurityRequirement().addList("mobileBearer")));
                    }
                });
            });
        };
    }

    private ApiResponse problem(String description) {
        return new ApiResponse().description(description).content(new Content()
                .addMediaType("application/problem+json", new MediaType()
                        .schema(new Schema<>().$ref("#/components/schemas/ApiProblem"))));
    }
}
