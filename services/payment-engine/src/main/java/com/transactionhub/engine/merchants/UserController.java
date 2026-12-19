package com.transactionhub.engine.merchants;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class UserController {

    private final UserService userService;

    UserController(UserService userService) {
        this.userService = userService;
    }

    record UserList(List<AuthenticatedUser> data) {}

    record ChangeRoleRequest(@NotNull UserRole role) {}

    @GetMapping("/v1/users")
    @PreAuthorize("hasAuthority('USERS_READ')")
    UserList list(@AuthenticationPrincipal AuthenticatedUser user) {
        return new UserList(userService.list(user.merchantId()));
    }

    @PatchMapping("/v1/users/{id}")
    @PreAuthorize("hasAuthority('USERS_MANAGE')")
    AuthenticatedUser changeRole(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id,
            @Valid @RequestBody ChangeRoleRequest request) {
        return userService.changeRole(user.merchantId(), id, request.role());
    }
}
