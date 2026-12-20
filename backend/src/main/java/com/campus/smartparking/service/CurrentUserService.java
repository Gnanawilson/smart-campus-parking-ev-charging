package com.campus.smartparking.service;

import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.repository.UserRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Service
public class CurrentUserService {

    private final UserRepository users;

    public CurrentUserService(UserRepository users) {
        this.users = users;
    }

    /** The JWT subject is the user's campus ID. */
    public AppUser currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || authentication.getName() == null) {
            throw ApiException.unauthorized("Login required");
        }
        return users.findByCampusIdIgnoreCase(authentication.getName())
                .orElseThrow(() -> ApiException.unauthorized("Unknown campus ID"));
    }
}
