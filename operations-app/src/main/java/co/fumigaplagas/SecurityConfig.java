package co.fumigaplagas;

import co.fumigaplagas.platform.security.JwtAuthenticationFilter;
import co.fumigaplagas.platform.web.ErrorEnvelope;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/** RNF-03: API sin estado con JWT (emitido por iam-service). Rutas de administracion solo para ADMIN; la app del tecnico, solo TECHNICIAN. */
@Configuration
public class SecurityConfig {

    private static final String[] ADMIN_ROUTES = {
            "/api/v1/technicians/**", "/api/v1/products/**", "/api/v1/orders/**", "/api/v1/dashboard", "/api/v1/dashboard/**"};

    /** App del tecnico (ADR-003). */
    private static final String[] TECHNICIAN_ROUTES = {"/api/v1/me/orders", "/api/v1/sync", "/api/v1/me/location", "/api/v1/me/last-readings"};

    @Bean
    SecurityFilterChain api(HttpSecurity http, @Value("${fumiga.jwt.secret}") String secret, ObjectMapper json)
            throws Exception {
        http.csrf(c -> c.disable())
                .cors(Customizer.withDefaults())
                .httpBasic(b -> b.disable())
                .formLogin(f -> f.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new JwtAuthenticationFilter(secret), UsernamePasswordAuthenticationFilter.class)
                .authorizeHttpRequests(a -> a
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        // /error publico: si no, cualquier 500 se disfraza de 401
                        .requestMatchers("/actuator/health", "/error").permitAll()
                        .requestMatchers("/api/v1/surveys/*").permitAll() // encuesta por enlace firmado (cliente 2026-12-12)
                        .requestMatchers(TECHNICIAN_ROUTES).hasRole("TECHNICIAN")
                        .requestMatchers(HttpMethod.GET, "/api/v1/me/orders/*/survey").hasRole("TECHNICIAN")
                        // Portal del cliente (RN-IAM-02: el controlador limita todo a su empresa)
                        .requestMatchers("/api/v1/me/services", "/api/v1/me/services/*", "/api/v1/me/services/*/photos/*", "/api/v1/me/services/*/tracking", "/api/v1/me/services/*/rating", "/api/v1/me/indicators", "/api/v1/me/alerts").hasRole("CUSTOMER")
                        .requestMatchers(HttpMethod.GET, "/api/v1/orders/tracking").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/orders/*/photos").hasRole("TECHNICIAN")
                        .requestMatchers(HttpMethod.GET, "/api/v1/orders/*/photos/*").hasAnyRole("ADMIN", "TECHNICIAN")
                        // ADR-005: documents-service lee la orden finalizada para emitir el certificado
                        .requestMatchers(HttpMethod.GET, "/api/v1/orders/*", "/api/v1/technicians").hasAnyRole("ADMIN", "SERVICE")
                        // HU-CLI-004: el cliente ve sus alertas (el caso de uso filtra por su empresa)
                        .requestMatchers(HttpMethod.GET, "/api/v1/alerts", "/api/v1/alerts/*").hasAnyRole("ADMIN", "CUSTOMER")
                        .requestMatchers("/api/v1/alerts/**", "/api/v1/alerts").hasRole("ADMIN")
                        .requestMatchers(ADMIN_ROUTES).hasRole("ADMIN")
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) ->
                                write(res, json, 401, ErrorEnvelope.of("AUTH_REQUIRED", "Inicia sesion para continuar")))
                        .accessDeniedHandler((req, res, ex) ->
                                write(res, json, 403, ErrorEnvelope.of("FORBIDDEN", "No tienes permiso para esta accion"))));
        return http.build();
    }

    private static void write(HttpServletResponse res, ObjectMapper json, int status, ErrorEnvelope body) throws IOException {
        res.setStatus(status);
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setCharacterEncoding("UTF-8");
        json.writeValue(res.getOutputStream(), body);
    }
}
