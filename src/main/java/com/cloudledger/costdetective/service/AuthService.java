package com.cloudledger.costdetective.service;

import com.cloudledger.costdetective.config.AppProperties;
import com.cloudledger.costdetective.exception.ApiException;
import com.cloudledger.costdetective.model.User;
import com.cloudledger.costdetective.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;

@Service
public class AuthService {

    private final UserRepository users;
    private final AppProperties properties;
    private final TransactionTemplate transactionTemplate;

    public AuthService(UserRepository users, AppProperties properties,
                       PlatformTransactionManager transactionManager) {
        this.users = users;
        this.properties = properties;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void requirePilotAccess(String email) {
        Set<String> allowed = properties.pilotAllowedEmails();
        if (!allowed.isEmpty() && !allowed.contains(email.toLowerCase(Locale.ROOT))) {
            throw new ApiException(HttpStatus.FORBIDDEN,
                    "This account does not have an active pilot. Contact the operator for access.");
        }
    }

    /**
     * Insert-or-update keyed by the immutable Google subject. A concurrent first
     * login is retried once so the unique constraint never becomes a 500.
     */
    public Long findOrCreateUser(String subject, String email) {
        String normalized = email.toLowerCase(Locale.ROOT);
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                return transactionTemplate.execute(status -> {
                    Optional<User> existing = users.findByGoogleSub(subject);
                    if (existing.isPresent()) {
                        User user = existing.get();
                        if (!normalized.equals(user.getEmail())) {
                            user.setEmail(normalized);
                        }
                        return user.getId();
                    }
                    return users.saveAndFlush(new User(subject, normalized)).getId();
                });
            } catch (org.springframework.dao.DataIntegrityViolationException ex) {
                if (attempt == 1) {
                    throw ex;
                }
            }
        }
        throw new IllegalStateException("Unable to resolve user");
    }

    public boolean emailAvailable(Long userId) {
        return properties.smtpConfigured() && users.findById(userId)
                .map(user -> !"dev:local".equals(user.getGoogleSub()))
                .orElse(false);
    }
}
