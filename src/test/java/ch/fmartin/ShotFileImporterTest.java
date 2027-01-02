package ch.fmartin;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ShotFileImporterTest {

    private final Logger logger = mock(Logger.class);
    private final HikariDataSource dataSource = mock(HikariDataSource.class);
    private final ShotFileImporter importer = newImporter();

    private ShotFileImporter newImporter() {
        // Without a Pushbullet key or a Gotify URL the notifier only logs.
        Notifier notifier = new Notifier(logger, null, null, null, AdapterConfiguration.DEFAULT_GOTIFY_PRIORITY);
        return new ShotFileImporter(logger, dataSource, new ShotDatabase(logger, dataSource, notifier),
                new ShotRecordMapper(notifier), notifier);
    }

    @Test
    void testParseNewCsvRecords_Exception() throws IOException {
        // given
        Path tempFile = Files.createTempFile("test", ".csv");
        int lastProcessedLine = 0;

        // Delete the file to cause an IOException
        Files.delete(tempFile);

        // when
        Exception exception = assertThrows(IOException.class, () -> {
            ShotFileImporter.parseNewCsvRecords(tempFile, lastProcessedLine);
        });

        // then
        assertNotNull(exception);
    }

    @Test
    void testProcessFile_Exception() throws Exception {
        // given
        Path filePath = mock(Path.class);
        when(filePath.getFileName()).thenReturn(Path.of("20210000.csv"));
        when(dataSource.getConnection()).thenThrow(new SQLException("Test exception"));

        // when
        Exception exception = assertThrows(SQLException.class, () -> importer.processFile(filePath));

        // then
        assertEquals("Test exception", exception.getMessage());
    }

    @Test
    void testProcessFile_PreservesOriginalExceptionWhenRollbackAndAutoCommitResetFail() throws Exception {
        // given
        Path filePath = Path.of("src/test/resources/reproduction/20250928.csv");
        PreparedStatement insertStmt = mock(PreparedStatement.class);
        Connection conn = mockConnection(insertStmt, 38);

        SQLException original = new SQLException("original");
        SQLException rollbackFailure = new SQLException("rollback failed");
        SQLException resetFailure = new SQLException("reset failed");
        when(insertStmt.executeUpdate()).thenThrow(original);
        doThrow(rollbackFailure).when(conn).rollback();
        doThrow(resetFailure).when(conn).setAutoCommit(true);

        // when
        SQLException thrown = assertThrows(SQLException.class, () -> importer.processFile(filePath));

        // then
        assertSame(original, thrown);
        assertEquals(List.of(rollbackFailure, resetFailure), List.of(thrown.getSuppressed()));
    }

    @Test
    void testProcessFile_LogsWarningWhenAutoCommitResetFailsAfterCommit() throws Exception {
        // given
        Path filePath = Path.of("src/test/resources/reproduction/20250928.csv");
        PreparedStatement insertStmt = mock(PreparedStatement.class);
        Connection conn = mockConnection(insertStmt, 38, 39);

        SQLException resetFailure = new SQLException("reset failed");
        doThrow(resetFailure).when(conn).setAutoCommit(true);

        // when
        importer.processFile(filePath);

        // then
        verify(conn).commit();
        verify(conn, never()).rollback();
        verify(logger).warn("Failed to restore auto-commit for file {}: {}", "20250928.csv", "reset failed", resetFailure);
    }

    private Connection mockConnection(PreparedStatement insertStmt, Integer firstLastLine, Integer... nextLastLines)
            throws SQLException {
        Connection conn = mock(Connection.class);
        PreparedStatement selectProgressStmt = mock(PreparedStatement.class);
        ResultSet progressRs = mock(ResultSet.class);
        when(dataSource.getConnection()).thenReturn(conn);
        when(conn.isValid(anyInt())).thenReturn(true);
        when(conn.createStatement()).thenReturn(mock(Statement.class));
        when(conn.prepareStatement(startsWith("SELECT last_processed_line"))).thenReturn(selectProgressStmt);
        when(selectProgressStmt.executeQuery()).thenReturn(progressRs);
        when(progressRs.next()).thenReturn(true);
        when(progressRs.getInt("last_processed_line")).thenReturn(firstLastLine, nextLastLines);
        when(conn.prepareStatement(ShotRecordMapper.INSERT_SIUSDATA_SHOT_SQL)).thenReturn(insertStmt);
        when(conn.prepareStatement(startsWith("INSERT INTO file_progress"))).thenReturn(mock(PreparedStatement.class));
        return conn;
    }
}
