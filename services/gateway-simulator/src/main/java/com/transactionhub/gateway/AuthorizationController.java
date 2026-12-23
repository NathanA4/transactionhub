package com.transactionhub.gateway;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AuthorizationController {

    private final AuthorizationService authorizations;
    private final SimulatorProperties properties;

    AuthorizationController(AuthorizationService authorizations, SimulatorProperties properties) {
        this.authorizations = authorizations;
        this.properties = properties;
    }

    /** @param reference the caller's own ID for this payment, used to make retries safe */
    record AuthorizeRequest(
            @NotBlank @Size(max = 100) String reference,
            @NotNull @Positive @Max(99_999_999) Long amount,
            @NotNull @Pattern(regexp = "[A-Z]{3}") String currency,
            @NotBlank @Size(max = 40) String cardToken) {}

    record AuthorizationResponse(Authorization authorization, String gateway) {}

    /** 201 for a new authorization, 200 when the reference was seen before and the first answer is returned. */
    @PostMapping("/v1/authorizations")
    ResponseEntity<AuthorizationResponse> authorize(@Valid @RequestBody AuthorizeRequest request) {
        AuthorizationService.Result result = authorizations.authorize(
                request.reference(), request.amount(), request.currency(), request.cardToken());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(new AuthorizationResponse(result.authorization(), properties.name()));
    }

    /** Lets a caller find out what happened after a timeout, without risking a second charge. */
    @GetMapping("/v1/authorizations/{reference}")
    AuthorizationResponse find(@PathVariable String reference) {
        return authorizations.find(reference)
                .map(authorization -> new AuthorizationResponse(authorization, properties.name()))
                .orElseThrow(() -> new SimulatorException(HttpStatus.NOT_FOUND, "authorization_not_found",
                        "No authorization with reference: " + reference));
    }

    @ExceptionHandler(SimulatorException.class)
    ResponseEntity<Map<String, Object>> handle(SimulatorException ex) {
        return error(ex.status(), ex.code(), ex.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Map<String, Object>> handleInvalid(MethodArgumentNotValidException ex) {
        var field = ex.getBindingResult().getFieldError();
        String message = field != null ? field.getField() + " " + field.getDefaultMessage() : "Invalid request";
        return error(HttpStatus.BAD_REQUEST, "invalid_request", message);
    }

    private static ResponseEntity<Map<String, Object>> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(Map.of("error", Map.of("code", code, "message", message)));
    }
}
