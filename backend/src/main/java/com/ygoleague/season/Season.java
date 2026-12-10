package com.ygoleague.season;

import com.ygoleague.league.League;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

/** One season of a league: its own pool, draft, rosters and schedule. Nothing carries over. */
@Entity
@Table(name = "season")
public class Season {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "league_id")
    private League league;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SeasonStatus status = SeasonStatus.SETUP;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    /** The setup wizard's step to resume at (YGO-32); null when it isn't in use. */
    @Column(name = "setup_step")
    private Integer setupStep;

    protected Season() {}

    public Season(League league, String name) {
        this.league = league;
        this.name = name;
    }

    public Long getId() { return id; }
    public League getLeague() { return league; }
    public String getName() { return name; }

    /**
     * How people see this season named (YGO-144): just its league's name, since every league since
     * YGO-140 is one season named after it; old multi-season leagues add the season's own name
     * ("Dev League · Season 2"), as the frontend does.
     */
    public String title() {
        String leagueName = league.getName();
        return name.equalsIgnoreCase(leagueName) ? leagueName : leagueName + " · " + name;
    }
    public SeasonStatus getStatus() { return status; }
    public Integer getSetupStep() { return setupStep; }
    public void setSetupStep(Integer setupStep) { this.setupStep = setupStep; }
    public Instant getCreatedAt() { return createdAt; }

    public void setName(String name) { this.name = name; }
    public void setStatus(SeasonStatus status) { this.status = status; }
}
