package com.playflow.security;

public record AuthenticatedUser(Long id, String email, String role) {}
