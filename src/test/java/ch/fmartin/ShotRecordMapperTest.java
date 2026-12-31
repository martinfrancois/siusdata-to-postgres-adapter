package ch.fmartin;

import de.siegmar.fastcsv.reader.CsvReader;
import de.siegmar.fastcsv.reader.CsvRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.StringReader;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class ShotRecordMapperTest {

    private final Logger logger = mock(Logger.class);
    // Without a Pushbullet key or a Gotify URL the notifier only logs.
    private final ShotRecordMapper mapper = new ShotRecordMapper(
            new Notifier(logger, null, null, null, AdapterConfiguration.DEFAULT_GOTIFY_PRIORITY));

    @Test
    void testSetIntegerField_Valid() throws SQLException {
        // given
        PreparedStatement stmt = mock(PreparedStatement.class);

        // when
        mapper.setIntegerField(stmt, 1, "123");

        // then
        verify(stmt).setInt(1, 123);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"abc", " "})
    void testSetIntegerField_Invalid(String valueStr) throws SQLException {
        // given
        PreparedStatement stmt = mock(PreparedStatement.class);

        // when
        mapper.setIntegerField(stmt, 1, valueStr);

        // then
        verify(stmt).setNull(1, Types.INTEGER);
    }

    @Test
    void testSetLongField_Valid() throws SQLException {
        // given
        PreparedStatement stmt = mock(PreparedStatement.class);

        // when
        mapper.setLongField(stmt, 1, "123456789");

        // then
        verify(stmt).setLong(1, 123456789L);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"abc", " "})
    void testSetLongField_Invalid(String valueStr) throws SQLException {
        // given
        PreparedStatement stmt = mock(PreparedStatement.class);

        // when
        mapper.setLongField(stmt, 1, valueStr);

        // then
        verify(stmt).setNull(1, Types.BIGINT);
    }

    @Test
    void testSetBooleanField_ValidTrue() throws SQLException {
        // given
        PreparedStatement stmt = mock(PreparedStatement.class);

        // when
        mapper.setBooleanField(stmt, 1, "1");

        // then
        verify(stmt).setBoolean(1, true);
    }

    @Test
    void testSetBooleanField_ValidFalse() throws SQLException {
        // given
        PreparedStatement stmt = mock(PreparedStatement.class);

        // when
        mapper.setBooleanField(stmt, 1, "0");

        // then
        verify(stmt).setBoolean(1, false);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    void testSetBooleanField_NullOrEmpty(String valueStr) throws SQLException {
        // given
        PreparedStatement stmt = mock(PreparedStatement.class);

        // when
        mapper.setBooleanField(stmt, 1, valueStr);

        // then
        verify(stmt).setNull(1, Types.BOOLEAN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "false", "yes"})
    void testSetBooleanField_InvalidValue(String valueStr) throws SQLException {
        // given
        PreparedStatement stmt = mock(PreparedStatement.class);

        // when
        mapper.setBooleanField(stmt, 1, valueStr);

        // then
        verify(stmt).setBoolean(1, false);
    }

    @Test
    void testSetTextField_Valid() throws SQLException {
        // given
        PreparedStatement stmt = mock(PreparedStatement.class);

        // when
        mapper.setTextField(stmt, 1, "text");

        // then
        verify(stmt).setString(1, "text");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    void testSetTextField_Invalid(String valueStr) throws SQLException {
        // given
        PreparedStatement stmt = mock(PreparedStatement.class);

        // when
        mapper.setTextField(stmt, 1, valueStr);

        // then
        verify(stmt).setNull(1, Types.VARCHAR);
    }

    @Test
    void testCalculateTimestamp_Valid() {
        // given
        String dateValue = "100000"; // intervals
        String fileName = "20210000.csv";

        // when
        Timestamp timestamp = mapper.calculateTimestamp(dateValue, fileName);

        // then
        LocalDateTime expectedDateTime = LocalDateTime.of(2021, 1, 1, 0, 16, 40);
        assertEquals(Timestamp.valueOf(expectedDateTime), timestamp);
    }

    @Test
    void testCalculateTimestamp_InvalidDateValue() {
        // given
        String dateValue = "abc";
        String fileName = "20210000.csv";

        // when
        Timestamp timestamp = mapper.calculateTimestamp(dateValue, fileName);

        // then
        assertNull(timestamp);
    }

    @Test
    void testCalculateTimestamp_ValueBeyondTimestampRange() {
        // given: 10 ms intervals that land about 29 million years after 2021, past what Timestamp can hold
        String dateValue = Long.toString(Long.MAX_VALUE / 10);
        String fileName = "20210000.csv";

        // when
        Timestamp timestamp = mapper.calculateTimestamp(dateValue, fileName);

        // then: the same result on every JDK, logged and stored as NULL like a non-numeric value
        assertNull(timestamp);
        verify(logger).error(startsWith("Invalid Date value '" + dateValue + "'"), any(ArithmeticException.class));
    }

    @Test
    void rejectsOverflowInTheFractionOfTheLastEpochSecond() {
        Instant instant = Instant.ofEpochSecond(Long.MAX_VALUE / 1000, 900_000_000);
        String value = intervalsSince2021(instant);

        assertThrows(ArithmeticException.class, instant::toEpochMilli);
        assertNull(mapper.calculateTimestamp(value, "20210000.csv"));
        verify(logger).error(startsWith("Invalid Date value '" + value + "'"), any(ArithmeticException.class));
    }

    @ParameterizedTest
    @ValueSource(ints = {-4713, 294277})
    void rejectsYearsOutsidePostgresTimestampRange(int year) {
        Instant instant = LocalDateTime.of(year, 7, 1, 12, 0).atZone(ZoneId.systemDefault()).toInstant();
        String value = intervalsSince2021(instant);

        assertNull(mapper.calculateTimestamp(value, "20210000.csv"));
        verify(logger).error(startsWith("Invalid Date value '" + value + "'"), any(ArithmeticException.class));
    }

    @ParameterizedTest
    @ValueSource(ints = {-4712, 294276})
    void acceptsPostgresBoundaryYears(int year) {
        Instant instant = LocalDateTime.of(year, 1, 1, 0, 0).atZone(ZoneId.systemDefault()).toInstant();
        assertEquals(Timestamp.from(instant), mapper.calculateTimestamp(intervalsSince2021(instant), "20210000.csv"));
    }

    private static String intervalsSince2021(Instant instant) {
        Instant start = LocalDateTime.of(2021, 1, 1, 0, 0).atZone(ZoneId.systemDefault()).toInstant();
        return Long.toString(Duration.between(start, instant).toMillis() / 10);
    }

    @Test
    void testCalculateTimestamp_InvalidFileName() {
        // given
        String dateValue = "100000";
        String fileName = "abc"; // filename less than 4 characters

        // when
        Exception exception = assertThrows(IllegalStateException.class, () -> mapper.calculateTimestamp(dateValue, fileName));

        // then
        assertNotNull(exception);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void testInsertRecordIntoDatabase(boolean inTime) throws SQLException, IOException {
        PreparedStatement stmt = mock(PreparedStatement.class);

        mapper.populateInsertStatement(stmt, shotRecord("100000", inTime), "20210000.csv");

        verify(stmt).setString(1, "20210000.csv");
        verify(stmt).setInt(2, 101);
        verify(stmt).setString(3, "10.5");
        verify(stmt).setInt(4, 2);
        verify(stmt).setInt(5, 3);
        verify(stmt).setString(6, "10");
        verify(stmt).setString(7, "9.8");
        verify(stmt).setString(8, "00:16:40");
        verify(stmt).setBoolean(9, true);
        verify(stmt).setString(10, "-1.2");
        verify(stmt).setString(11, "3.4");
        verify(stmt).setBoolean(12, inTime);
        verify(stmt).setString(13, "11");
        verify(stmt).setBoolean(14, !inTime);
        verify(stmt).setBoolean(15, false);
        verify(stmt).setInt(16, 14);
        verify(stmt).setInt(17, 15);
        verify(stmt).setInt(18, 16);
        verify(stmt).setInt(19, 17);
        verify(stmt).setInt(20, 18);
        verify(stmt).setInt(21, 19);
        verify(stmt).setLong(22, 3_000_000_000L);
        verify(stmt).setInt(23, 21);
        verify(stmt).setTimestamp(24, Timestamp.valueOf("2021-01-01 00:16:40"));
        verify(stmt).setInt(25, 23);
        verify(stmt).setInt(26, 24);
        verify(stmt).setInt(27, 25);
        verify(stmt).setInt(28, 26);
        verify(stmt).setInt(29, 27);
        verifyNoMoreInteractions(stmt);
    }

    @Test
    void invalidDateBindsNullTimestamp() throws SQLException, IOException {
        PreparedStatement stmt = mock(PreparedStatement.class);

        mapper.populateInsertStatement(stmt, shotRecord("invalid", true), "20210000.csv");

        verify(stmt).setNull(24, Types.TIMESTAMP);
    }

    private static CsvRecord shotRecord(String date, boolean inTime) throws IOException {
        // Across both rows each of the four boolean columns has a distinct pair of values.
        String row = String.join(";",
                "101", "10.5", "2", "3", "10", "9.8", "00:16:40", "1",
                "-1.2", "3.4", inTime ? "1" : "0", "11", inTime ? "0" : "1", "0",
                "14", "15", "16", "17", "18", "19", "3000000000", "21", date,
                "23", "24", "25", "26", "27");
        try (CsvReader<CsvRecord> csv = CsvReader.builder().fieldSeparator(';').ofCsvRecord(new StringReader(row))) {
            return csv.iterator().next();
        }
    }
}
