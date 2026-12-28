package com.aquagrow.warehouse;

import static org.assertj.core.api.Assertions.assertThat;

import liquibase.changelog.ChangeLogParameters;
import liquibase.changelog.DatabaseChangeLog;
import liquibase.parser.ChangeLogParserFactory;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.jupiter.api.Test;

/** Liquibase knows a released changeset by its file path too: under a new path it would run again. */
class ChangelogPathTest {

    private static final String CHANGELOG = "warehouse/db/changelog/db.changelog-master.xml";

    @Test
    void everyChangesetKeepsItsReleasedPath() throws Exception {
        try (var accessor = new ClassLoaderResourceAccessor()) {
            DatabaseChangeLog changeLog = ChangeLogParserFactory.getInstance()
                    .getParser(CHANGELOG, accessor)
                    .parse(CHANGELOG, new ChangeLogParameters(), accessor);

            assertThat(changeLog.getChangeSets()).isNotEmpty().allSatisfy(changeSet ->
                    assertThat(changeSet.getFilePath()).startsWith("db/changelog/changesets/"));
        }
    }
}
