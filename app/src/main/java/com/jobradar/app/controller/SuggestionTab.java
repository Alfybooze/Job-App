package com.jobradar.app.controller;

import com.jobradar.app.service.SuggestedBoards;
import com.jobradar.app.service.source.CareerBoard;

import java.util.ArrayList;
import java.util.List;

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
    }

    /** "Last used" first (if the user has any boards), then the suggested groups. */
    static List<SuggestionTab> of(List<CareerBoard> recent, List<SuggestedBoards.Group> groups) {
        List<SuggestionTab> tabs = new ArrayList<>();
        if (!recent.isEmpty()) {
            tabs.add(new SuggestionTab("Last used", recent.stream().map(b -> Chip.of(b.slug(), b)).toList()));
        }
        for (SuggestedBoards.Group g : groups) {
            tabs.add(new SuggestionTab(g.label(),
                    g.suggestions().stream().map(s -> Chip.of(s.name(), s.board())).toList()));
        }
        return tabs;
    }
}
