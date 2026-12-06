package com.jobradar.app.service;

import com.jobradar.app.model.AppUser;
import com.jobradar.app.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Maps the Google (OIDC) principal to our own {@link AppUser}, creating it on first login. */
@Service
@RequiredArgsConstructor
public class CurrentUserService {

    private final AppUserRepository users;

    @Transactional
    public AppUser resolve(OidcUser principal) {
        AppUser user = users.findByGoogleSub(principal.getSubject()).orElseGet(AppUser::new);
        user.setGoogleSub(principal.getSubject());
        user.setEmail(principal.getEmail());
        user.setName(principal.getFullName());
        user.setPictureUrl(principal.getPicture());
        return users.save(user);
    }
}
