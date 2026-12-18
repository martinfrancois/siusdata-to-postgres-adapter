package ch.fmartin;

import com.fasterxml.jackson.core.Version;
import com.fasterxml.jackson.core.util.VersionUtil;
import com.fasterxml.jackson.databind.cfg.PackageVersion;
import edu.berkeley.cs.jqf.fuzz.guidance.Guidance;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;

import java.io.InputStream;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathFactory;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JQF depends on an older jackson-databind than the Jackson BOM in the fuzzTest suite of build.gradle.kts. Remove this
 * test and the BOM line when JQF itself brings the BOM's jackson-databind version or a newer one:
 * https://github.com/martinfrancois/siusdata-to-postgres-adapter/issues/349
 */
class JqfJacksonTest {

    private static final String JQF_CORE_POM = "/META-INF/maven/edu.berkeley.cs.jqf/jqf-core/pom.xml";

    @Test
    void jqfDeclaresAnOlderJacksonThanTheClasspathHas() throws Exception {
        String declared = jacksonDatabindDeclaredByJqf();
        assertTrue(declared.matches("\\d+\\.\\d+\\.\\d+"),
                "jqf-core declares jackson-databind as '" + declared + "', not a plain version; read it another way");
        Version version = VersionUtil.parseVersion(declared, "com.fasterxml.jackson.core", "jackson-databind");
        assertTrue(version.compareTo(PackageVersion.VERSION) < 0, "JQF brings jackson-databind " + declared
                + " by itself, at least the " + PackageVersion.VERSION + " from the Jackson BOM");
    }

    private static String jacksonDatabindDeclaredByJqf() throws Exception {
        try (InputStream pom = Guidance.class.getResourceAsStream(JQF_CORE_POM)) {
            assertNotNull(pom, "jqf-core no longer ships " + JQF_CORE_POM);
            Document document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(pom);
            return XPathFactory.newInstance().newXPath()
                    .evaluate("/project/dependencies/dependency[artifactId='jackson-databind']/version", document)
                    .trim();
        }
    }
}
