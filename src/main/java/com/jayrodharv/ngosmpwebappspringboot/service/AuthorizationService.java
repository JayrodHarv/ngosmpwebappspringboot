package com.jayrodharv.ngosmpwebappspringboot.service;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import com.jayrodharv.ngosmpwebappspringboot.model.Permission;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class AuthorizationService {

    public void requirePermission(
            CustomUserDetails user,
            Permission permission) {
        if (!user.hasPermission(permission)) {
            log.warn("Insufficient permissions: User '{}' missing '{}' permission",
                user.getUserId(),
                permission.name()
            );
            throw new AccessDeniedException("Missing permission: " + permission);
        }
    }

    public void requireOwnOrAll(
            CustomUserDetails user,
            Permission ownPermission,
            Permission allPermission,
            boolean isOwner) {
        if (user.hasPermission(allPermission)) {
            return;
        }

        if (isOwner && user.hasPermission(ownPermission)) {
            return;
        }

        log.warn("Insufficient permissions: User '{}' lacks access; requires '{}' permission",
            user.getUserId(),
            allPermission.name()
        );

        throw new AccessDeniedException(
                "Insufficient permissions");
    }
}