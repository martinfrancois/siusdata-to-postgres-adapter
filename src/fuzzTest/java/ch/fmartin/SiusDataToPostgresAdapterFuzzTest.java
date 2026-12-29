package ch.fmartin;

import com.pholser.junit.quickcheck.From;
import de.siegmar.fastcsv.reader.CsvRecord;
import edu.berkeley.cs.jqf.junit5.FuzzTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.helpers.NOPLogger;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Coverage-guided fuzz tests for the path a shot line takes from the file into the insert statement.
 * {@code ./gradlew fuzz} runs a campaign. {@code ./gradlew check} replays the corpus the last campaign
 * saved and the inputs under {@value #REGRESSION_INPUTS}, where failing inputs go once they are fixed.
 */
@ExtendWith(SavedInputsExtension.class)
class SiusDataToPostgresAdapterFuzzTest {

    private static final String REGRESSION_INPUTS = "src/fuzzTest/regression/everyLineWithAllFieldsFillsEveryColumn";

    // Column 1 is the file name, columns 2 to 29 hold the fields of the line.
    private static final List<Integer> ALL_COLUMNS = IntStream.rangeClosed(1, ShotFile.FIELD_COUNT + 1).boxed().toList();

    private static final ShotRecordMapper MAPPER = new ShotRecordMapper(
            new Notifier(NOPLogger.NOP_LOGGER, null, null, null, AdapterConfiguration.DEFAULT_GOTIFY_PRIORITY) {
                @Override
                void sendNotifications(String title, String message) {
                    // Every malformed field reports an error, and the fuzzer must not send those anywhere.
                }
            });

    /**
     * {@code seeds} has to be a constant, so it repeats the directory the build passes in. This test keeps
     * the two in step: renaming a method or moving the directory fails here instead of silently skipping
     * the committed inputs.
     */
    @Test
    void everyFuzzTestReplaysTheCommittedInputsNamedAfterIt() {
        Path regressionInputs = Path.of(System.getProperty("fuzz.regressionInputs"));
        List<Method> fuzzTests = Arrays.stream(SiusDataToPostgresAdapterFuzzTest.class.getDeclaredMethods())
                .filter(method -> method.isAnnotationPresent(FuzzTest.class))
                .toList();
        assertFalse(fuzzTests.isEmpty(), "no @FuzzTest method found");
        for (Method fuzzTest : fuzzTests) {
            Path expected = regressionInputs.resolve(fuzzTest.getName());
            Path seeds = Path.of(fuzzTest.getAnnotation(FuzzTest.class).seeds()).toAbsolutePath().normalize();
            assertEquals(expected, seeds, "seeds of " + fuzzTest.getName());
            assertTrue(Files.isDirectory(seeds), seeds + " is not a directory");
        }
    }

    /**
     * A line with a value the column cannot hold must still fill every column, with NULL where the
     * value does not fit. An exception or an unset parameter would make the insert fail, and the
     * adapter would then retry the whole file forever.
     */
    @FuzzTest(seeds = REGRESSION_INPUTS)
    void everyLineWithAllFieldsFillsEveryColumn(@From(ShotFileGenerator.class) ShotFile shotFile) {
        List<CsvRecord> records = parse(shotFile);
        assertEquals(shotFile.lines().size(), records.size(), "lines read from the file");

        for (CsvRecord csvRecord : records) {
            List<Integer> filledColumns = new ArrayList<>();
            try {
                MAPPER.populateInsertStatement(recordingStatement(filledColumns), csvRecord, shotFile.name());
            } catch (SQLException e) {
                throw new AssertionError("the recording statement never throws", e);
            }
            assertEquals(ALL_COLUMNS, filledColumns.stream().sorted().toList(), "columns filled for " + csvRecord);
        }
    }

    private static List<CsvRecord> parse(ShotFile shotFile) {
        try {
            Path file = Files.createTempFile("siusdata-fuzz", ".csv");
            try {
                Files.writeString(file, shotFile.content());
                return ShotFileImporter.parseNewCsvRecords(file, 0);
            } finally {
                Files.delete(file);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // Records the parameter index of every call that sets a parameter, the only setters that take an index
    // and a value. Any other call fails the test, because filling the statement must neither execute it
    // nor change its settings.
    private static PreparedStatement recordingStatement(List<Integer> filledColumns) {
        return (PreparedStatement) Proxy.newProxyInstance(
                PreparedStatement.class.getClassLoader(),
                new Class<?>[]{PreparedStatement.class},
                (proxy, method, args) -> {
                    if (!method.getName().startsWith("set") || method.getParameterCount() < 2
                            || !(args[0] instanceof Integer parameterIndex)) {
                        throw new AssertionError("unexpected call to " + method);
                    }
                    filledColumns.add(parameterIndex);
                    return null;
                });
    }
}
