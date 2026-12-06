package com.jobradar.app.controller;

import jakarta.servlet.http.HttpSession;

import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;

/**
 * Where the user's latest "Save search" is, kept in their session. Checking job sites can take a while,
 * and the save carries on on the server if the user leaves the page. So when they come back, the New search
 * page can show it as still saving, or show how it ended, rather than a blank form.
 */
record SearchSaveState(Status status, Instant startedAt, String message, String error, SearchForm form)
        implements Serializable {

    enum Status { SAVING, SAVED, FAILED }

    private static final String KEY = "jobradar.searchSave";

    /** A save older than this that never finished (the server restarted mid-save, say) is forgotten. */
    private static final Duration GIVE_UP_AFTER = Duration.ofMinutes(5);

    static void saving(HttpSession session) {
        session.setAttribute(KEY, new SearchSaveState(Status.SAVING, Instant.now(), null, null, null));
    }

    static void saved(HttpSession session, String message) {
        session.setAttribute(KEY, new SearchSaveState(Status.SAVED, Instant.now(), message, null, null));
    }

    static void failed(HttpSession session, String error, SearchForm form) {
        session.setAttribute(KEY, new SearchSaveState(Status.FAILED, Instant.now(), null, error, form));
    }

    /** The current state, or null if there is none. */
    static SearchSaveState get(HttpSession session) {
        if (!(session.getAttribute(KEY) instanceof SearchSaveState state)) {
            return null;
        }
        if (state.status == Status.SAVING && state.startedAt.isBefore(Instant.now().minus(GIVE_UP_AFTER))) {
            clear(session);
            return null;
        }
        return state;
    }

    static void clear(HttpSession session) {
        session.removeAttribute(KEY);
    }
}
