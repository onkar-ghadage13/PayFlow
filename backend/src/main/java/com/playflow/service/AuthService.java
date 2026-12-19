package com.playflow.service;

import com.playflow.dto.ApiDtos.AuthResponse;
import com.playflow.dto.ApiDtos.LoginRequest;
import com.playflow.dto.ApiDtos.RegisterRequest;
import org.springframework.stereotype.Service;

/** Compatibility API facade. Credentials and user records are owned by User Service. */
@Service
public class AuthService {
    private final UserDirectoryClient users;

    public AuthService(UserDirectoryClient users) { this.users = users; }

    public AuthResponse register(RegisterRequest request) {
        return users.register(request);
    }

    public AuthResponse login(LoginRequest request) {
        return users.login(request);
    }
}
