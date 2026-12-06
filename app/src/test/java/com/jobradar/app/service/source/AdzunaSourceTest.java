package com.jobradar.app.service.source;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AdzunaSourceTest {

    @Test
    void remoteOnlyWhenTitleLocationOrDescriptionClearlySaysSo() {
        assertThat(AdzunaSource.isRemote("Remote Java Developer", "Lagos", "")).isTrue();
        assertThat(AdzunaSource.isRemote("Java Developer", "Remote", "")).isTrue();
        assertThat(AdzunaSource.isRemote("Java Developer", "Lagos", "This is a fully remote role.")).isTrue();
        assertThat(AdzunaSource.isRemote("Java Developer", "Lagos", "We are a remote-first company.")).isTrue();

        assertThat(AdzunaSource.isRemote("Java Developer", "Lagos", "No remote work; on-site 5 days a week.")).isFalse();
        assertThat(AdzunaSource.isRemote("Java Developer", "Lagos", "Experience with remote debugging.")).isFalse();
        assertThat(AdzunaSource.isRemote("Java Developer", null, null)).isFalse();
    }
}
