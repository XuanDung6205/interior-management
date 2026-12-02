package org.example.eshop.commerce.security;

import org.example.eshop.commerce.common.ApiError;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import tools.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

@Configuration
public class CommerceSecurityConfiguration {
    @Bean OAuth2AuthorizedClientRepository commerceAuthorizedClientRepository() {
        return new DiscardingOAuth2AuthorizedClientRepository();
    }
    private static void json(ObjectMapper mapper,HttpServletResponse response,int status,Object body) throws IOException {
        response.setStatus(status); response.setContentType("application/json"); mapper.writeValue(response.getOutputStream(),body);
    }
        // lấy username
    @Bean UserDetailsService commerceUserDetailsService(UserDirectory users) {
        return username -> {
            var account=users.findByUsername(username).orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));
            if(!account.enabled()) throw new org.springframework.security.authentication.DisabledException("Account unavailable");
            return account.principal();
        };
    }
    @Bean PasswordEncoder commercePasswordEncoder() {
        var encoder=(DelegatingPasswordEncoder) PasswordEncoderFactories.createDelegatingPasswordEncoder();
        encoder.setDefaultPasswordEncoderForMatches(new BCryptPasswordEncoder());
        return encoder;
    }
    @Bean SecurityFilterChain commerceSecurity(HttpSecurity http,
            UserDirectory users,
            UserDetailsService commerceUserDetailsService,
            PasswordEncoder commercePasswordEncoder,
            ObjectMapper mapper,
            ObjectProvider<GoogleLoginSuccessHandler> googleLoginHandlers,
            OAuth2AuthorizedClientRepository authorizedClients,
            @org.springframework.beans.factory.annotation.Value("${app.frontend-url:http://127.0.0.1:5173}") String frontendUrl) throws Exception {
        var provider=new DaoAuthenticationProvider(commerceUserDetailsService); // bắt lại reqquest username, password
        provider.setPasswordEncoder(commercePasswordEncoder);
        http.authenticationProvider(provider)
            .csrf(csrf -> csrf.ignoringRequestMatchers(request -> "POST".equals(request.getMethod()) && (request.getContextPath()+"/api/payments/sepay/webhook").equals(request.getRequestURI())).csrfTokenRepository(new HttpSessionCsrfTokenRepository()).csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/reviews/images/*").permitAll()
                .requestMatchers("/api/admin/users","/api/admin/users/**").hasRole("ADMIN")
                .requestMatchers("/api/admin","/api/admin/**").hasAnyRole("ADMIN","STAFF")
                .requestMatchers("/api/cart/merge","/api/checkout","/api/checkout/**","/api/orders","/api/orders/**","/api/notifications","/api/notifications/**","/api/wishlist","/api/wishlist/**","/api/reviews","/api/reviews/**","/api/account","/api/account/**").authenticated()
                .anyRequest().permitAll())
            .exceptionHandling(errors -> errors
                .authenticationEntryPoint((request,response,error) -> json(mapper,response,401,new ApiError("AUTHENTICATION_REQUIRED","Sign in to continue.")))
                .accessDeniedHandler((request,response,error) -> json(mapper,response,403,new ApiError(error instanceof CsrfException ? "CSRF_INVALID" : "FORBIDDEN",error instanceof CsrfException ? "Refresh the security token and try again." : "You do not have permission to perform this action."))))
            .formLogin(login -> login.loginProcessingUrl("/api/session/login")
                    //authentication là đối tượng mà spring security vừa xác thực xong
                .successHandler((request,response,authentication) -> json(mapper,response,200,SessionController.sessionView(authentication)))
                .failureHandler((request,response,error) -> json(mapper,response,401,new ApiError("INVALID_CREDENTIALS","Invalid username or password."))))
            .logout(logout -> logout.logoutUrl("/api/session/logout")
                .invalidateHttpSession(true)
                .clearAuthentication(true)
                .deleteCookies("JSESSIONID")
                .logoutSuccessHandler((request,response,authentication) -> json(mapper,response,200,SessionController.sessionView(null))))
            .requestCache(cache -> cache.disable())
            .addFilterBefore(new SessionRefreshFilter(users,mapper),AuthorizationFilter.class);
        GoogleLoginSuccessHandler googleHandler = googleLoginHandlers.getIfAvailable();
        if (googleHandler != null && isGoogleEnabled()) {
            http.oauth2Login(oauth -> oauth
                    .successHandler(googleHandler)
                    .authorizedClientRepository(authorizedClients)
                    .failureHandler((request,response,error) -> response.sendRedirect(
                            frontendUrl.replaceAll("/+$", "") + "/login?oauth=failed")));
        }
        return http.build();
    }

    @org.springframework.beans.factory.annotation.Value("${app.google.enabled:false}")
    private boolean googleEnabled;

    private boolean isGoogleEnabled() { return googleEnabled; }
}
