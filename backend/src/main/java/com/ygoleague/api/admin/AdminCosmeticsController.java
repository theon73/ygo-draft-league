package com.ygoleague.api.admin;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.cosmetic.Cosmetics;
import com.ygoleague.cosmetic.Cosmetics.ReportedUpload;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Reported uploads (YGO-279): site admins only (SecurityConfig, {@code /api/admin/**}). */
@RestController
public class AdminCosmeticsController {

    private final Cosmetics cosmetics;

    public AdminCosmeticsController(Cosmetics cosmetics) {
        this.cosmetics = cosmetics;
    }

    @GetMapping("/api/admin/cosmetics/reports")
    public List<ReportedUpload> reports() {
        return cosmetics.openReports();
    }

    @PostMapping("/api/admin/cosmetics/reports/{key}/remove")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable String key, @AuthenticationPrincipal CurrentUser user) {
        cosmetics.remove(key, user.userId());
    }

    @PostMapping("/api/admin/cosmetics/reports/{key}/dismiss")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void dismiss(@PathVariable String key, @AuthenticationPrincipal CurrentUser user) {
        cosmetics.dismiss(key, user.userId());
    }
}
