package ch.fmartin;

import edu.berkeley.cs.jqf.fuzz.ei.ZestGuidance;
import edu.berkeley.cs.jqf.fuzz.guidance.GuidanceException;
import edu.berkeley.cs.jqf.junit5.FuzzTest;
import edu.berkeley.cs.jqf.junit5.JUnit5FuzzConfig;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Random;

/**
 * Starts a campaign from the inputs that the last one saved. JQF's JUnit 5 runner starts every campaign from
 * nothing, unless it gets a guidance that already has inputs.
 */
class SavedInputsExtension implements BeforeEachCallback {

    @Override
    public void beforeEach(ExtensionContext context) throws IOException {
        Class<?> testClass = context.getRequiredTestClass();
        Method method = context.getRequiredTestMethod();
        // The build sets this only for a campaign, not for a replay.
        String savedInputs = System.getProperty("fuzz.savedInputs");
        if (savedInputs == null || !method.isAnnotationPresent(FuzzTest.class)) {
            return;
        }
        File[] seeds = Path.of(savedInputs, testClass.getName(), method.getName(), "corpus").toFile().listFiles();
        JUnit5FuzzConfig.installGuidance(new CampaignGuidance(
                testClass.getName() + "#" + method.getName(),
                Duration.parse("PT" + System.getProperty("jqf.fuzz.duration")),
                JUnit5FuzzConfig.from(testClass, method).outputDirectory(),
                seeds));
    }

    /**
     * Writes the input of each trial to {@code .cur_input} just before the trial, so the input is still there after
     * a trial that never returns or ends the JVM. Zest writes the file before the generator has drawn all its bytes,
     * and JQF cannot replay such an incomplete input. The build turns that off.
     */
    private static class CampaignGuidance extends ZestGuidance {

        CampaignGuidance(String testName, Duration duration, File outputDirectory, File[] seeds) throws IOException {
            super(testName, duration, null, outputDirectory, seeds, new Random());
        }

        @Override
        public void beforeRun() {
            GuidanceException.wrap(() -> writeCurrentInputToFile(currentInputFile));
        }
    }
}
