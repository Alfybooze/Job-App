package com.jobradar.app.controller;

import com.jobradar.app.model.JobSearch.MatchMode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;
import java.util.Arrays;
import java.util.List;

/** Serializable because a rejected form is kept in the session (see SearchSaveState). */
@Data
public class SearchForm implements Serializable {

    @NotBlank(message = "Enter at least one keyword")
    @Size(max = 500)
    private String keywords;

    @Size(max = 500)
    private String excludeKeywords;

    @Size(max = 255)
    private String location;

    private boolean includeRemote;

    /** Optional job site links, one per line (or comma-separated). Each is checked before the search is saved. */
    @Size(max = 2000)
    private String sites;

    public List<String> siteLinks() {
        if (sites == null || sites.isBlank()) {
            return List.of();
        }
        return Arrays.stream(sites.split("[\\r\\n,]+")).map(String::strip).filter(s -> !s.isEmpty()).distinct().toList();
    }

    private MatchMode matchMode = MatchMode.ANY;
}
