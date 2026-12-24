package com.jobradar.app.controller;

import com.jobradar.app.model.JobMatch;
import com.jobradar.app.repository.JobMatchRepository;
import com.jobradar.app.service.AiMatchReviewer;
import com.jobradar.app.service.BoardLinks;
import com.jobradar.app.service.MatchNotifier;
import com.jobradar.app.service.Region;
import com.jobradar.app.service.ResumeReader;
import com.jobradar.app.service.source.Text;
import jakarta.mail.MessagingException;
import org.springframework.web.multipart.MultipartFile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.MailException;
import com.jobradar.app.service.JobScanService;
import com.jobradar.app.service.JobStore;
import com.jobradar.app.service.SuggestedBoards;
import com.jobradar.app.model.JobSearch;
import com.jobradar.app.repository.JobSearchRepository;
import com.jobradar.app.service.source.CareerBoard;
import com.jobradar.app.service.source.CareerBoardClient;
import com.jobradar.app.service.source.JobSource;
import com.jobradar.app.model.AppUser;
import com.jobradar.app.repository.AppUserRepository;
import com.jobradar.app.service.CurrentUserService;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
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
    private final SuggestedBoards suggestedBoards;
    private final ResumeReader resumeReader;
    private final BoardLinks boardLinks;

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
    public String newSearch(@AuthenticationPrincipal OidcUser principal, Model model, HttpSession session,
                            @CookieValue(name = TIME_ZONE_COOKIE, required = false) String timeZone) {
        return searchForm(principal, model, session, null, timeZone);
    }

    @GetMapping("/searches/{id}/edit")
    public String editSearch(@AuthenticationPrincipal OidcUser principal, @PathVariable Long id, Model model,
                             HttpSession session,
                             @CookieValue(name = TIME_ZONE_COOKIE, required = false) String timeZone) {
        return searchForm(principal, model, session, ownSearch(principal, id), timeZone);
    }

    /**
     * The browser's time zone, e.g. "Africa/Lagos", which the search form saves so the page can show companies in
     * the user's region straight away.
     */
    static final String TIME_ZONE_COOKIE = "jobradar_tz";

    /** The time zone if it looks like an IANA id; anything else is ignored. */
    private static String cleanTimeZone(String timeZone) {
        return timeZone != null && timeZone.length() <= 64 && timeZone.matches("[A-Za-z0-9_+\\-/]+") ? timeZone : "";
    }

    private static Region regionOf(String timeZone) {
        return Region.fromTimeZone(timeZone).orElse(null);
    }

    /** The New search page, or the same form filled in from {@code editing}. */
    private String searchForm(OidcUser principal, Model model, HttpSession session, JobSearch editing,
                              String timeZone) {
        SearchSaveState save = SearchSaveState.get(session);
        if (save != null && save.status() == SearchSaveState.Status.SAVED) {
            return "redirect:/searches";   // finished while the user was away; that page shows the result
        }
        AppUser user = prepare(principal, model, editing == null ? "new-search" : "searches");
        String tz = cleanTimeZone(timeZone);
        model.addAttribute("suggestionTabs", SuggestionTab.of(recentBoards(user), boardLinks, suggestedBoards.current(regionOf(tz))));
        model.addAttribute("suggestionTz", tz);
        model.addAttribute("shuffleWait", SuggestedBoards.SHUFFLE_COOLDOWN.toSeconds());
        session.setAttribute(SUGGESTIONS_SHOWN_AT, Instant.now());
        Long editId = editing == null ? null : editing.getId();
        if (save != null && save.status() == SearchSaveState.Status.FAILED
                && Objects.equals(save.form().getEditId(), editId)) {
            model.addAttribute("error", save.error());
            model.addAttribute("searchForm", save.form());
            model.addAttribute("formFromServer", true);
            SearchSaveState.clear(session);
        } else {
            // Still checking sites: the page shows it and waits.
            model.addAttribute("saving", save != null && save.status() == SearchSaveState.Status.SAVING);
            model.addAttribute("searchForm", editing == null ? new SearchForm() : SearchForm.from(editing, boardLinks::url));
        }
        return "search-new";
    }

    private static final int MAX_RECENT_BOARDS = 6;

    /** The job boards on the user's searches, most recently used first, without repeats. */
    private List<CareerBoard> recentBoards(AppUser user) {
        return searches.findByUserOrderByCreatedAtDesc(user).stream()
                .flatMap(s -> s.boardList().stream())
                .distinct()
                .limit(MAX_RECENT_BOARDS)
                .toList();
    }

    /** When this session last got a mix of suggestions, for the Shuffle button's cooldown. */
    private static final String SUGGESTIONS_SHOWN_AT = "jobradar.suggestionsShownAt";

    /**
     * The search form's Shuffle button: a new random mix of suggested boards. Allowed once the cooldown since the
     * page loaded (or the last shuffle) has passed; before that, 429 with the seconds left.
     */
    @GetMapping("/searches/suggestions")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> shuffleSuggestions(@AuthenticationPrincipal OidcUser principal,
                                                                  HttpSession session,
                                                                  @RequestParam(required = false) String tz) {
        Instant now = Instant.now();
        if (session.getAttribute(SUGGESTIONS_SHOWN_AT) instanceof Instant shownAt) {
            long wait = Duration.between(now, shownAt.plus(SuggestedBoards.SHUFFLE_COOLDOWN)).toSeconds();
            if (wait > 0) {
                return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("retryIn", wait));
            }
        }
        session.setAttribute(SUGGESTIONS_SHOWN_AT, now);
        AppUser user = currentUser.resolve(principal);
        return ResponseEntity.ok(Map.of(
                "tabs", SuggestionTab.of(recentBoards(user), boardLinks, suggestedBoards.shuffled(regionOf(cleanTimeZone(tz)))),
                "retryIn", SuggestedBoards.SHUFFLE_COOLDOWN.toSeconds()));
    }

    /**
     * The current mix for the browser's time zone, the same one the page would have rendered with it. The page asks
     * for this once when it was rendered without the time zone (a first visit) or with an old one. Not a shuffle, so
     * no cooldown.
     */
    @GetMapping("/searches/suggestions/current")
    @ResponseBody
    public Map<String, Object> currentSuggestions(@AuthenticationPrincipal OidcUser principal,
                                                  @RequestParam(required = false) String tz) {
        AppUser user = currentUser.resolve(principal);
        return Map.of("tabs", SuggestionTab.of(recentBoards(user), boardLinks, suggestedBoards.current(regionOf(cleanTimeZone(tz)))));
    }

    /** Polled by the New search page while a save is in progress. */
    @GetMapping("/searches/new/status")
    @ResponseBody
    public Map<String, String> saveStatus(HttpSession session) {
        SearchSaveState save = SearchSaveState.get(session);
        return Map.of("status", save == null ? "NONE" : save.status().name());
    }

    @GetMapping("/searches")
    public String searchList(@AuthenticationPrincipal OidcUser principal, Model model, HttpSession session) {
        AppUser user = prepare(principal, model, "searches");
        SearchSaveState save = SearchSaveState.get(session);
        if (save != null && save.status() == SearchSaveState.Status.SAVED) {
            model.addAttribute("message", save.message());
            model.addAttribute("searchSaved", true);   // lets the page clear the browser's form draft
            SearchSaveState.clear(session);
        }
        model.addAttribute("searches", searches.findByUserOrderByCreatedAtDesc(user));
        model.addAttribute("sources", sources.stream().filter(JobSource::isEnabled).map(JobSource::name).toList());
        model.addAttribute("boardLinks", boardLinks);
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
        model.addAttribute("resumeAccept", ResumeReader.ACCEPT);
        model.addAttribute("resumeMaxBytes", ResumeReader.MAX_BYTES);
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

    /** Newest 200 matches; once the user has a resume, best AI fit first and unscored ones last. */
    private List<JobMatch> sortedMatches(AppUser user) {
        List<JobMatch> userMatches = matches.findTop200BySearch_UserOrderByMatchedAtDescScoreDesc(user);
        if (!user.hasResume()) {
            return userMatches;
        }
        return userMatches.stream()
                .sorted(Comparator.comparing(JobMatch::getAiFit, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    // --- Actions ---

    /**
     * Saves a search. The outcome goes in the session rather than in flash attributes: checking sites can
     * take a while, and if the user leaves the page meanwhile, this still runs to the end and the New search
     * page picks the outcome up when they come back (see SearchSaveState).
     */
    @PostMapping("/searches")
    public String create(@AuthenticationPrincipal OidcUser principal,
                         @Valid @ModelAttribute SearchForm form, BindingResult errors, HttpSession session) {
        SearchSaveState.saving(session);
        try {
            return saveSearch(principal, form, errors, session);
        } catch (RuntimeException e) {
            log.warn("Saving a search failed", e);
            return rejectForm(form, "Something went wrong saving the search. Please try again.", session);
        }
    }

    private String saveSearch(OidcUser principal, SearchForm form, BindingResult errors, HttpSession session) {
        if (errors.hasErrors()) {
            return rejectForm(form, errors.getAllErrors().getFirst().getDefaultMessage(), session);
        }
        List<String> links = form.siteLinks();
        if (links.size() > MAX_SITES) {
            return rejectForm(form, "Add at most " + MAX_SITES + " job sites per search.", session);
        }

        // Check every site before saving anything: each must be a public job board we can read.
        List<CareerBoardClient.CheckedBoard> checked = new ArrayList<>();
        for (String link : links) {
            try {
                checked.add(boardClient.resolve(link));
            } catch (CareerBoardClient.UnsupportedSiteException e) {
                return rejectForm(form, e.getMessage(), session);
            }
        }

        JobSearch search;
        if (form.isEditing()) {
            search = ownSearch(principal, form.getEditId());
        } else {
            search = new JobSearch();
            search.setUser(currentUser.resolve(principal));
        }
        search.setKeywords(form.getKeywords().trim());
        search.setExcludeKeywords(form.getExcludeKeywords());
        search.setLocation(form.getLocation() == null ? null : form.getLocation().trim());
        search.setIncludeRemote(form.isIncludeRemote());
        search.setMatchMode(form.getMatchMode());
        search.setSites(checked.isEmpty() ? null : checked.stream()
                .map(c -> c.board().spec()).distinct().collect(Collectors.joining(", ")));
        search = searches.save(search);

        // Store the jobs the check just downloaded, so the search shows results straight away.
        checked.forEach(c -> store.saveNew(c.jobs()));
        int found = (form.isEditing() ? store.rematch(search) : store.matchExisting(search)).size();
        scanner.scanAsync();

        String saved = form.isEditing() ? "Search updated. " : "Search saved. ";
        String foundText = form.isEditing() ? found + " new matches" : found + " existing jobs matched";
        if (checked.isEmpty()) {
            SearchSaveState.saved(session, saved + foundText
                    + "; scanning job boards now, so refresh in a minute for more.");
        } else {
            String boards = checked.stream()
                    .map(c -> boardLinks.label(c.board()) + ": " + c.jobs().size() + " open jobs")
                    .collect(Collectors.joining("; "));
            SearchSaveState.saved(session, saved + "Checked " + boards + ". " + foundText + ".");
        }
        return "redirect:/searches";
    }

    private static final int MAX_SITES = 5;

    /** Shows an error and keeps what the user typed in the form. */
    private static String rejectForm(SearchForm form, String error, HttpSession session) {
        SearchSaveState.failed(session, error, form);
        return form.isEditing() ? "redirect:/searches/" + form.getEditId() + "/edit" : "redirect:/searches/new";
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

    /**
     * Takes the user's resume (PDF or Word), keeps its text and has the AI re-score their matches against it.
     * Files over the upload limit never get here: see UploadErrors.
     */
    @PostMapping("/resume")
    public String uploadResume(@AuthenticationPrincipal OidcUser principal,
                               @RequestParam(name = "resume", required = false) MultipartFile file,
                               RedirectAttributes redirect) {
        if (file == null || file.isEmpty()) {
            redirect.addFlashAttribute("error", "Choose your resume to upload: a PDF or Word file.");
            return "redirect:/settings";
        }
        String fileName = cleanFileName(file.getOriginalFilename());
        String text;
        try {
            text = resumeReader.read(fileName, file.getBytes());
        } catch (ResumeReader.UnreadableResumeException e) {
            redirect.addFlashAttribute("error", e.getMessage());
            return "redirect:/settings";
        } catch (IOException e) {
            log.warn("Reading an uploaded resume failed", e);
            redirect.addFlashAttribute("error", "The upload didn't come through. Please try again.");
            return "redirect:/settings";
        }

        AppUser user = currentUser.resolve(principal);
        boolean changed = !Objects.equals(text, user.getResumeText());
        user.setResumeText(text);
        user.setResumeFileName(fileName);
        user.setResumeUploadedAt(Instant.now());
        users.save(user);
        // The page plays a tick animation and says "Saved" (see settings.html).
        redirect.addFlashAttribute("resumeSaved", true);
        if (changed) {
            matches.clearAiReviews(user);
            if (reviewer.isEnabled()) {
                reviewer.reviewPendingAsync();
                redirect.addFlashAttribute("resumeNote",
                        "The AI is re-scoring your matches against this resume; refresh the Matches page in a minute.");
            }
        }
        return "redirect:/settings";
    }

    @PostMapping("/resume/delete")
    public String deleteResume(@AuthenticationPrincipal OidcUser principal, RedirectAttributes redirect) {
        AppUser user = currentUser.resolve(principal);
        if (user.hasResume()) {
            user.setResumeText(null);
            user.setResumeFileName(null);
            user.setResumeUploadedAt(null);
            users.save(user);
            matches.clearAiReviews(user);
            redirect.addFlashAttribute("message", "Resume removed. Matches are no longer scored by AI.");
        }
        return "redirect:/settings";
    }

    /** The name to show for an upload: no folder path (some browsers send one), at most 200 characters. */
    static String cleanFileName(String original) {
        if (original == null || original.isBlank()) {
            return "resume";
        }
        String name = original.substring(Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\')) + 1).strip();
        return name.isEmpty() ? "resume" : Text.truncate(name, 200);
    }

    private JobSearch ownSearch(OidcUser principal, Long id) {
        AppUser user = currentUser.resolve(principal);
        return searches.findByIdAndUser(id, user)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
