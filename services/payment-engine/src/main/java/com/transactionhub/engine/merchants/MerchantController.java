package com.transactionhub.engine.merchants;

import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.common.web.CurrencyParameter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class MerchantController {

    private final MerchantService merchantService;

    MerchantController(MerchantService merchantService) {
        this.merchantService = merchantService;
    }

    record SignUpRequest(
            @NotBlank @Size(max = 120) String businessName,
            @NotBlank String defaultCurrency,
            @NotBlank @Size(max = 120) String fullName,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank String password) {

        /** Keeps the password out of logs if the request is ever printed. */
        @Override
        public String toString() {
            return "SignUpRequest[businessName=" + businessName + ", email=" + email + "]";
        }
    }

    record UpdateRequest(
            @Size(max = 120) @Pattern(regexp = "(?s).*\\S.*", message = "must not be blank") String name,
            String defaultCurrency) {}

    record MerchantResponse(
            UUID id, String name, CurrencyCode defaultCurrency, MerchantStatus status, Instant createdAt) {

        static MerchantResponse from(Merchant merchant) {
            return new MerchantResponse(merchant.getId(), merchant.getName(), merchant.getDefaultCurrency(),
                    merchant.getStatus(), merchant.getCreatedAt());
        }
    }

    record SignUpResponse(MerchantResponse merchant, AuthenticatedUser owner) {}

    @PostMapping("/v1/merchants")
    @ResponseStatus(HttpStatus.CREATED)
    SignUpResponse signUp(@Valid @RequestBody SignUpRequest request) {
        User owner = merchantService.signUp(request.businessName(),
                CurrencyParameter.parse(request.defaultCurrency(), "default_currency"), request.fullName(),
                request.email(), request.password());
        return new SignUpResponse(MerchantResponse.from(owner.getMerchant()), AuthenticatedUser.from(owner));
    }

    /** Always the caller's own merchant. There is no ID in the path to tamper with. */
    @GetMapping("/v1/merchant")
    MerchantResponse current(@AuthenticationPrincipal AuthenticatedUser user) {
        return MerchantResponse.from(merchantService.get(user.merchantId()));
    }

    @PatchMapping("/v1/merchant")
    @PreAuthorize("hasAuthority('MERCHANT_UPDATE')")
    MerchantResponse update(
            @AuthenticationPrincipal AuthenticatedUser user, @Valid @RequestBody UpdateRequest request) {
        CurrencyCode currency = request.defaultCurrency() == null
                ? null
                : CurrencyParameter.parse(request.defaultCurrency(), "default_currency");
        return MerchantResponse.from(merchantService.update(user.merchantId(), request.name(), currency));
    }
}
