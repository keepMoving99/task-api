package com.example.task_api.auth;

public record AppUser(Long id, String username, String passwordHash) {
}