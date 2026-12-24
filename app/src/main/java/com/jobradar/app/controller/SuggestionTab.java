package com.jobradar.app.controller;

import com.jobradar.app.service.BoardLinks;
import com.jobradar.app.service.SuggestedBoards;
import com.jobradar.app.service.source.CareerBoard;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * One tab of suggested job boards on the search form, e.g. "Crypto & web3". The page renders these, and the
 * Shuffle button gets the same shape back as JSON, so both draw the same chips.
 */
public record SuggestionTab(String label, List<Chip> chips) {

    /** A company to add with one tap: its name, its board's page and a tooltip such as "stripe (Greenhouse)". */
    public record Chip(String name, String url, String title) {

        static Chip of(String name, CareerBoard board) {
            return new Chip(name, board.pageUrl(), board.label());
        }

        /** A board from the user's own searches, which may be a careers page. Null if its page is gone. */
        static Chip ofRecent(CareerBoard board, BoardLinks links) {
            String url = links.url(board);
            if (url == null) {
                return null;
            }
            return board.isPage() ? new Chip(links.label(board), url, url) : of(board.slug(), board);
        }
    }

    /** "Last used" first (if the user has any boards), then the suggested groups. */
    static List<SuggestionTab> of(List<CareerBoard> recent, BoardLinks links, List<SuggestedBoards.Group> groups) {
        List<SuggestionTab> tabs = new ArrayList<>();
        List<Chip> recentChips = recent.stream().map(b -> Chip.ofRecent(b, links)).filter(Objects::nonNull).toList();
        if (!recentChips.isEmpty()) {
            tabs.add(new SuggestionTab("Last used", recentChips));
        }
        for (SuggestedBoards.Group g : groups) {
            tabs.add(new SuggestionTab(g.label(),
                    g.suggestions().stream().map(s -> Chip.of(s.name(), s.board())).toList()));
        }
        return tabs;
    }
}
