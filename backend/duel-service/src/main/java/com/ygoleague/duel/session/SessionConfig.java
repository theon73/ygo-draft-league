package com.ygoleague.duel.session;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

import java.time.Clock;
import java.util.Arrays;

/** The socket endpoint, the internal API's guard, tokens and the idle sweep. */
@Configuration
@EnableWebSocket
@EnableScheduling
public class SessionConfig implements WebSocketConfigurer, WebMvcConfigurer {

    private final DuelSocket socket;
    private final String secret;
    private final String[] allowedOrigins;

    public SessionConfig(DuelSocket socket, @Value("${app.secret}") String secret,
                         @Value("${app.sessions.allowed-origins}") String allowedOrigins) {
        this.socket = socket;
        this.secret = secret;
        this.allowedOrigins = Arrays.stream(allowedOrigins.split(",")).map(String::strip).filter(s -> !s.isEmpty()).toArray(String[]::new);
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(socket, "/duel-socket").setAllowedOrigins(allowedOrigins);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new InternalAuth(secret)).addPathPatterns("/internal/**");
    }

    @Bean
    static Clock clock() {
        return Clock.systemUTC();
    }

    /** Tokens need the secret; without one there's no bean (injected as an empty Optional), and no one can join. */
    @Bean
    static DuelTokens duelTokens(@Value("${app.secret}") String secret, Clock clock) {
        return secret == null || secret.isBlank() ? null : new DuelTokens(secret, clock);
    }
}
