package com.ygoleague.api;

import com.ygoleague.league.ArchivedLeagueGuard;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** MVC interceptors: archived leagues are read-only (YGO-103). */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final ArchivedLeagueGuard archivedLeagues;

    public WebConfig(ArchivedLeagueGuard archivedLeagues) {
        this.archivedLeagues = archivedLeagues;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(archivedLeagues).addPathPatterns("/api/leagues/**");
    }
}
