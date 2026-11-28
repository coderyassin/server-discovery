package org.yascode.server_discovery.config.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        return http
                .csrf(csrf -> csrf.ignoringRequestMatchers("/eureka/**"))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/actuator/health/**").permitAll()
                        .requestMatchers("/eureka/**").hasRole("EUREKA_CLIENT")
                        .anyRequest().hasRole("EUREKA_ADMIN"))
                .httpBasic(Customizer.withDefaults())
                .build();
    }

    @Bean
    UserDetailsService users(
            @Value("${discovery.client.password}") String clientPwd,
            @Value("${discovery.admin.password}") String adminPwd,
            PasswordEncoder encoder) {
        return new InMemoryUserDetailsManager(
                User.withUsername("eureka-client").password(encoder.encode(clientPwd)).roles("EUREKA_CLIENT").build(),
                User.withUsername("eureka-admin").password(encoder.encode(adminPwd)).roles("EUREKA_ADMIN", "EUREKA_CLIENT").build());
    }

    @Bean
    PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }
}
