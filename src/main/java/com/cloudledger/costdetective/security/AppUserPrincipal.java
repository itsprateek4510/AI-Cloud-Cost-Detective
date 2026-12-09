package com.cloudledger.costdetective.security;

/** Authenticated caller resolved from the bearer token. */
public record AppUserPrincipal(Long id, String email, String googleSub) {
}
