package com.ygoleague.api.friend;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.friend.Friends;
import com.ygoleague.friend.Friends.FriendsView;
import com.ygoleague.friend.Friends.LinkPreview;
import com.ygoleague.friend.Friends.Relation;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Friends (YGO-81): the Friends page, requests by user id (the ladder's public user ids), and personal friend links
 * ({@code /friend/<code>} in the frontend; the preview works signed out, like other invite links).
 */
@RestController
public class FriendController {

    public record Result(Relation relation) {}

    public record Link(String code) {}

    private final Friends friends;

    public FriendController(Friends friends) {
        this.friends = friends;
    }

    @GetMapping("/api/friends")
    public FriendsView view(@AuthenticationPrincipal CurrentUser user) {
        return friends.view(user);
    }

    @PostMapping("/api/friends/link")
    public Link newLink(@AuthenticationPrincipal CurrentUser user) {
        return new Link(friends.newLink(user));
    }

    @PostMapping("/api/friends/{userId}/request")
    public Result request(@PathVariable String userId, @AuthenticationPrincipal CurrentUser user) {
        return new Result(friends.request(userId, user));
    }

    @PostMapping("/api/friends/{userId}/accept")
    public Result accept(@PathVariable String userId, @AuthenticationPrincipal CurrentUser user) {
        friends.accept(userId, user);
        return new Result(Relation.FRIENDS);
    }

    /** Decline their request, cancel yours, or remove a friend. */
    @DeleteMapping("/api/friends/{userId}")
    public Result remove(@PathVariable String userId, @AuthenticationPrincipal CurrentUser user) {
        friends.remove(userId, user);
        return new Result(Relation.NONE);
    }

    @GetMapping("/api/friend-links/{code}")
    public LinkPreview preview(@PathVariable String code, @AuthenticationPrincipal CurrentUser user) {
        return friends.preview(code, user);
    }

    @PostMapping("/api/friend-links/{code}/accept")
    public Result acceptLink(@PathVariable String code, @AuthenticationPrincipal CurrentUser user) {
        return new Result(friends.acceptLink(code, user));
    }
}
