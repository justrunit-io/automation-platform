package com.enterprise.automation.engine.git;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GitReleaseSpecTest {

    @Test
    void parsesGithubSpec() {
        String json = """
                {
                  "provider": "GITHUB",
                  "owner": "acme",
                  "repo": "batch",
                  "tag": "v1.2.3",
                  "assetName": "batch-linux-amd64",
                  "args": ["--nightly"],
                  "tokenEnv": "GITHUB_TOKEN",
                  "executable": true
                }
                """;
        GitReleaseSpec spec = GitReleaseSpec.parse(json);
        spec.validate();
        assertThat(spec.owner()).isEqualTo("acme");
        assertThat(spec.repo()).isEqualTo("batch");
        assertThat(spec.tag()).isEqualTo("v1.2.3");
        assertThat(spec.assetName()).isEqualTo("batch-linux-amd64");
        assertThat(spec.args()).containsExactly("--nightly");
        assertThat(spec.cacheKey()).contains("GITHUB").contains("acme").contains("v1.2.3");
    }

    @Test
    void requiresAssetSelector() {
        String json = """
                {"provider":"GITHUB","owner":"a","repo":"b","tag":"v1"}
                """;
        GitReleaseSpec spec = GitReleaseSpec.parse(json);
        assertThatThrownBy(spec::validate).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void allowsDirectUrl() {
        String json = """
                {"directAssetUrl":"https://example.com/files/tool.bin","assetName":"tool.bin"}
                """;
        GitReleaseSpec spec = GitReleaseSpec.parse(json);
        spec.validate();
        assertThat(spec.directAssetUrl()).startsWith("https://");
    }
}
