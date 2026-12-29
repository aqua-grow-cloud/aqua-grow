package com.aquagrow.warehouse;

import static org.assertj.core.api.Assertions.assertThat;

import liquibase.changelog.ChangeLogParameters;
import liquibase.changelog.DatabaseChangeLog;
import liquibase.parser.ChangeLogParserFactory;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

/** Liquibase knows a released changeset by its file path too: under a new path it would run again. */
class ChangelogPathTest {

    private static final String CHANGELOG = "warehouse/db/changelog/db.changelog-master.xml";

    @Test
    void everyChangesetKeepsItsReleasedPath() throws Exception {
        try (var accessor = new ClassLoaderResourceAccessor()) {
            DatabaseChangeLog changeLog = ChangeLogParserFactory.getInstance()
                    .getParser(CHANGELOG, accessor)
                    .parse(CHANGELOG, new ChangeLogParameters(), accessor);

            assertThat(changeLog.getChangeSets()).isNotEmpty().allSatisfy(changeSet -> {
                String file = Path.of(changeSet.getChangeLog().getPhysicalFilePath()).getFileName().toString();
                String released = "db/changelog/changesets/" + file;
                assertThat(changeSet.getFilePath())
                        .as("%s needs logicalFilePath=\"%s\" on its <databaseChangeLog>", file, released)
                        .isEqualTo(released);
            });

            // A file the master changelog does not include would pass unchecked, and never run
            Path folder = Path.of(getClass().getResource("/warehouse/db/changelog/changesets").toURI());
            try (Stream<Path> files = Files.list(folder)) {
                assertThat(changeLog.getChangeSets())
                        .extracting(changeSet -> Path.of(changeSet.getChangeLog().getPhysicalFilePath())
                                .getFileName().toString())
                        .containsAll(files.map(file -> file.getFileName().toString()).toList());
            }
        }
    }
}
