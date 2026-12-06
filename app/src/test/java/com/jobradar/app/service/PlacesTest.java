package com.jobradar.app.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PlacesTest {

    @Test
    void findsPlacesAfterRestrictionPhrases() {
        assertThat(Places.limitsIn("You must be based in the UK or Ireland.")).containsExactly("united kingdom", "ireland");
        assertThat(Places.limitsIn("Candidates must reside in Canada.")).containsExactly("canada");
        assertThat(Places.limitsIn("You must be authorized to work in the United States.")).containsExactly("united states");
        assertThat(Places.limitsIn("We're open to candidates in Nigeria, Ghana and Kenya.")).containsExactly("nigeria", "ghana", "kenya");
        assertThat(Places.limitsIn("Applicants should be located within EMEA")).containsExactly("emea");
        assertThat(Places.limitsIn("Only residents of Germany can apply.")).containsExactly("germany");
    }

    @Test
    void findsPlaceOnlyPhrases() {
        assertThat(Places.limitsIn("Remote (US only)")).containsExactly("united states");
        assertThat(Places.limitsIn("This is a UK-based only role.")).containsExactly("united kingdom");
        assertThat(Places.limitsIn("EU residents only, please.")).containsExactly("europe");
    }

    @Test
    void ignoresDescriptionsThatDontLimitWhere() {
        assertThat(Places.limitsIn("Work from anywhere in the world. Join us!")).isEmpty();
        assertThat(Places.limitsIn("Our customers are in the US, UK and Germany.")).isEmpty();
        assertThat(Places.limitsIn("You don't need to be based in the US.")).isEmpty();
        assertThat(Places.limitsIn("We can't hire candidates who must be based in the US due to tax.")).isEmpty();
        assertThat(Places.limitsIn("Come work with us, we're open to candidates from anywhere.")).isEmpty();
        assertThat(Places.limitsIn(null)).isEmpty();
    }

    @Test
    void lowerCaseUsIsNotTheCountry() {
        assertThat(Places.limitsIn("Candidates must be based in a place that suits us.")).isEmpty();
    }

    @Test
    void aliasesShareOnePlace() {
        assertThat(Places.aliasesOf("US")).contains("united states", "usa", "us");
        assertThat(Places.aliasesOf("Lagos")).containsExactly("lagos");
    }
}
