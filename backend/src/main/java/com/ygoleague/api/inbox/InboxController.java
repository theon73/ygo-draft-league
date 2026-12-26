package com.ygoleague.api.inbox;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.inbox.Inbox;
import com.ygoleague.inbox.InboxEvents;
import com.ygoleague.inbox.SiteInvites;
import com.ygoleague.inbox.SiteInvites.Invitable;
import com.ygoleague.inbox.SiteInvites.Joined;
import com.ygoleague.inbox.SiteInvites.SendRequest;
import com.ygoleague.inbox.SiteInvites.Sent;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** The header's bell (YGO-82) and invites sent from the site to friends. */
@RestController
public class InboxController {

    public record Unread(int unread) {}

    private final Inbox inbox;
    private final SiteInvites invites;
    private final InboxEvents events;

    public InboxController(Inbox inbox, SiteInvites invites, InboxEvents events) {
        this.inbox = inbox;
        this.invites = invites;
        this.events = events;
    }

    /** Your live notifications (YGO-260): an {@code inbox} event whenever one reaches you; refetch the inbox then. */
    @GetMapping(value = "/api/inbox/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(@AuthenticationPrincipal CurrentUser user) {
        return events.subscribe(user.userId());
    }

    @GetMapping("/api/inbox")
    public Inbox.InboxView inbox(@AuthenticationPrincipal CurrentUser user) {
        return inbox.view(user);
    }

    /** Polled by the header, so cheap: the count only. */
    @GetMapping("/api/inbox/unread")
    public Unread unread(@AuthenticationPrincipal CurrentUser user) {
        return new Unread(inbox.unread(user));
    }

    @PostMapping("/api/inbox/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void read(@PathVariable String id, @AuthenticationPrincipal CurrentUser user) {
        inbox.read(id, user);
    }

    @PostMapping("/api/inbox/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void readAll(@AuthenticationPrincipal CurrentUser user) {
        inbox.readAll(user);
    }

    // ---- Invites ----

    @GetMapping("/api/gauntlets/{id}/invitable")
    public List<Invitable> gauntletInvitable(@PathVariable String id, @AuthenticationPrincipal CurrentUser user) {
        return invites.gauntletInvitable(id, user);
    }

    @PostMapping("/api/gauntlets/{id}/site-invites")
    public Sent inviteToGauntlet(@PathVariable String id, @RequestBody SendRequest body, @AuthenticationPrincipal CurrentUser user) {
        return invites.inviteToGauntlet(id, body, user);
    }

    @GetMapping("/api/leagues/{id}/invitable")
    public List<Invitable> leagueInvitable(@PathVariable String id, @AuthenticationPrincipal CurrentUser user) {
        return invites.leagueInvitable(id, user);
    }

    @PostMapping("/api/leagues/{id}/site-invites")
    public Sent inviteToLeague(@PathVariable String id, @RequestBody SendRequest body, @AuthenticationPrincipal CurrentUser user) {
        return invites.inviteToLeague(id, body, user);
    }

    @PostMapping("/api/site-invites/{id}/accept")
    public Joined accept(@PathVariable String id, @AuthenticationPrincipal CurrentUser user) {
        return invites.accept(id, user);
    }

    @PostMapping("/api/site-invites/{id}/decline")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decline(@PathVariable String id, @AuthenticationPrincipal CurrentUser user) {
        invites.decline(id, user);
    }
}
