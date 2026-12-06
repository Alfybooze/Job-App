package com.jobradar.app.controller;

import com.jobradar.app.model.JobMatch;
import com.jobradar.app.repository.JobMatchRepository;
import com.jobradar.app.service.AiMatchReviewer;
import com.jobradar.app.service.MatchNotifier;
import jakarta.mail.MessagingException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.MailException;
import com.jobradar.app.service.JobScanService;
import com.jobradar.app.service.JobStore;
import com.jobradar.app.model.JobSearch;
import com.jobradar.app.repository.JobSearchRepository;
import com.jobradar.app.service.source.CareerBoardClient;
import com.jobradar.app.service.source.JobSource;
import com.jobradar.app.model.AppUser;
import com.jobradar.app.repository.AppUserRepository;
import com.jobradar.app.service.CurrentUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.time.Duration;
import java.time.Instant;
import java.util.stream.Collectors;

@Slf4j
@Controller
@RequiredArgsConstructor
public class DashboardController {

    private final CurrentUserService currentUser;
    private final AppUserRepository users;
    private final JobSearchRepository searches;
    private final JobMatchRepository matches;
    private final JobStore store;
    private final JobScanService scanner;
    private final List<JobSource> sources;
    private final AiMatchReviewer reviewer;
    private final CareerBoardClient boardClient;
    private final MatchNotifier notifier;

    @GetMapping("/login")
    public String login() {
        return "login";
    }

    // --- Pages. Each one shows the sidebar, so each gets the same base attributes from prepare(). ---

    @GetMapping("/")
    public String dashboard(@AuthenticationPrincipal OidcUser principal, Model model) {
        AppUser user = prepare(principal, model, "dashboard");
        List<JobSearch> userSearches = searches.findByUserOrderByCreatedAtDesc(user);
        List<JobMatch> userMatches = sortedMatches(user);
        model.addAttribute("activeSearchCount", userSearches.stream().filter(JobSearch::isActive).count());
        model.addAttribute("newMatchCount",
                matches.countBySearch_UserAndMatchedAtAfter(user, Instant.now().minus(Duration.ofHours(24))));
        model.addAttribute("topMatches", userMatches.subList(0, Math.min(5, userMatches.size())));
        model.addAttribute("hasSearches", !userSearches.isEmpty());
        return "dashboard";
    }

    @GetMapping("/searches/new")
    public String newSearch(@AuthenticationPrincipal OidcUser principal, Model model) {
        prepare(principal, model, "new-search");
        if (!model.containsAttribute("searchForm")) {
            model.addAttribute("searchForm", new SearchForm());
        }
        return "search-new";
    }

    @GetMapping("/searches")
    public String searchList(@AuthenticationPrincipal OidcUser principal, Model model) {
        AppUser user = prepare(principal, model, "searches");
        model.addAttribute("searches", searches.findByUserOrderByCreatedAtDesc(user));
        model.addAttribute("sources", sources.stream().filter(JobSource::isEnabled).map(JobSource::name).toList());
        return "searches";
    }

    @GetMapping("/matches")
    public String matchList(@AuthenticationPrincipal OidcUser principal, Model model) {
        AppUser user = prepare(principal, model, "matches");
        model.addAttribute("matches", sortedMatches(user));
        return "matches";
    }

    @GetMapping("/settings")
    public String settingsPage(@AuthenticationPrincipal OidcUser principal, Model model) {
        prepare(principal, model, "settings");
        return "settings";
    }

    /** Attributes every page needs: the user, which sidebar item is active, and the sidebar counts. */
    private AppUser prepare(OidcUser principal, Model model, String page) {
        AppUser user = currentUser.resolve(principal);
        model.addAttribute("user", user);
        model.addAttribute("page", page);
        model.addAttribute("searchCount", searches.countByUser(user));
        model.addAttribute("matchCount", matches.countBySearch_User(user));
        model.addAttribute("aiEnabled", reviewer.isEnabled());
        model.addAttribute("mailEnabled", notifier.isEnabled());
        return user;
    }

    /** Newest 200 matches; once the user has a profile, best AI fit first and unscored ones last. */
    private List<JobMatch> sortedMatches(AppUser user) {
        List<JobMatch> userMatches = matches.findTop200BySearch_UserOrderByMatchedAtDescScoreDesc(user);
        if (user.getProfile() == null) {
            return userMatches;
        }
        return userMatches.stream()
                .sorted(Comparator.comparing(JobMatch::getAiFit, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    // --- Actions ---

    @PostMapping("/searches")
    public String create(@AuthenticationPrincipal OidcUser principal,
                         @Valid @ModelAttribute SearchForm form, BindingResult errors,
                         RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            return rejectForm(form, errors.getAllErrors().getFirst().getDefaultMessage(), redirect);
        }
        List<String> links = form.siteLinks();
        if (links.size() > MAX_SITES) {
            return rejectForm(form, "Add at most " + MAX_SITES + " job sites per search.", redirect);
        }

        // Check every site before saving anything: each must be a public job board we can read.
        List<CareerBoardClient.CheckedBoard> checked = new ArrayList<>();
        for (String link : links) {
            try {
                checked.add(boardClient.resolve(link));
            } catch (CareerBoardClient.UnsupportedSiteException e) {
                return rejectForm(form, e.getMessage(), redirect);
            }
        }

        AppUser user = currentUser.resolve(principal);
        JobSearch search = new JobSearch();
        search.setUser(user);
        search.setKeywords(form.getKeywords().trim());
        search.setExcludeKeywords(form.getExcludeKeywords());
        search.setLocation(form.getLocation() == null ? null : form.getLocation().trim());
        search.setRemoteOnly(form.isRemoteOnly());
        search.setMatchMode(form.getMatchMode());
        search.setSites(checked.isEmpty() ? null : checked.stream()
                .map(c -> c.board().spec()).distinct().collect(Collectors.joining(", ")));
        search = searches.save(search);

        // Store the jobs the check just downloaded, so the search shows results straight away.
        checked.forEach(c -> store.saveNew(c.jobs()));
        int existing = store.matchExisting(search).size();
        scanner.scanAsync();

        if (checked.isEmpty()) {
            redirect.addFlashAttribute("message", "Search saved. " + existing
                    + " existing jobs matched; scanning job boards now, so refresh in a minute for more.");
        } else {
            String boards = checked.stream()
                    .map(c -> c.board().label() + ": " + c.jobs().size() + " open jobs")
                    .collect(Collectors.joining("; "));
            redirect.addFlashAttribute("message", "Search saved. Checked " + boards + ". "
                    + existing + " match your keywords.");
        }
        return "redirect:/searches";
    }

    private static final int MAX_SITES = 5;

    /** Shows an error and keeps what the user typed in the form. */
    private static String rejectForm(SearchForm form, String error, RedirectAttributes redirect) {
        redirect.addFlashAttribute("error", error);
        redirect.addFlashAttribute("searchForm", form);
        return "redirect:/searches/new";
    }

    @PostMapping("/searches/{id}/toggle")
    @Transactional
    public String toggle(@AuthenticationPrincipal OidcUser principal, @PathVariable Long id) {
        JobSearch search = ownSearch(principal, id);
        search.setActive(!search.isActive());
        return "redirect:/searches";
    }

    @PostMapping("/searches/{id}/delete")
    @Transactional
    public String delete(@AuthenticationPrincipal OidcUser principal, @PathVariable Long id) {
        JobSearch search = ownSearch(principal, id);
        matches.deleteBySearch(search);
        searches.delete(search);
        return "redirect:/searches";
    }

    /** The "Scan now" button appears on several pages; go back to whichever one it was on. */
    @PostMapping("/scan")
    public String scanNow(@RequestParam(defaultValue = "/") String back, RedirectAttributes redirect) {
        scanner.scanAsync();
        redirect.addFlashAttribute("message", "Scan started. Refresh in a minute to see new matches.");
        return "redirect:" + (SCAN_RETURN_PAGES.contains(back) ? back : "/");
    }

    private static final Set<String> SCAN_RETURN_PAGES = Set.of("/", "/searches", "/matches");

    @PostMapping("/settings")
    @Transactional
    public String settings(@AuthenticationPrincipal OidcUser principal,
                           @RequestParam(defaultValue = "false") boolean emailAlerts,
                           RedirectAttributes redirect) {
        AppUser user = currentUser.resolve(principal);
        user.setEmailAlerts(emailAlerts);
        users.save(user);
        redirect.addFlashAttribute("message", emailAlerts ? "Email alerts are on." : "Email alerts are off.");
        return "redirect:/settings";
    }

    @PostMapping("/settings/test-email")
    public String testEmail(@AuthenticationPrincipal OidcUser principal, RedirectAttributes redirect) {
        AppUser user = currentUser.resolve(principal);
        try {
            notifier.sendTest(user);
            redirect.addFlashAttribute("message", "Test email sent to " + user.getEmail()
                    + ". If it isn't in your inbox within a minute, check spam.");
        } catch (IllegalStateException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        } catch (MailException | MessagingException e) {
            log.warn("Test email to user {} failed", user.getId(), e);
            redirect.addFlashAttribute("error", "Sending failed: " + e.getMessage()
                    + ". Check MAIL_USERNAME and MAIL_PASSWORD (for Gmail, an App Password).");
        }
        return "redirect:/settings";
    }

    @PostMapping("/profile")
    public String profile(@AuthenticationPrincipal OidcUser principal,
                          @RequestParam(defaultValue = "") String profile,
                          RedirectAttributes redirect) {
        if (profile.length() > AppUser.MAX_PROFILE) {
            redirect.addFlashAttribute("error", "Keep your profile under " + AppUser.MAX_PROFILE + " characters.");
            return "redirect:/settings";
        }
        String cleaned = profile.isBlank() ? null : profile.strip();
        AppUser user = currentUser.resolve(principal);
        if (Objects.equals(cleaned, user.getProfile())) {
            return "redirect:/settings";
        }
        user.setProfile(cleaned);
        users.save(user);
        matches.clearAiReviews(user);

        if (cleaned != null && reviewer.isEnabled()) {
            reviewer.reviewPendingAsync();
            redirect.addFlashAttribute("message", "Profile saved. Claude is re-scoring your matches; refresh in a minute.");
        } else {
            redirect.addFlashAttribute("message", "Profile saved.");
        }
        return "redirect:/settings";
    }

    private JobSearch ownSearch(OidcUser principal, Long id) {
        AppUser user = currentUser.resolve(principal);
        return searches.findByIdAndUser(id, user)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
