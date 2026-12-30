package es.ull.project.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;

/**
 * Access to the messaging contract shared with the algorithm module ({@code contract/} at the
 * repository root): the AsyncAPI document, the JSON Schemas of the message bodies and the
 * examples.
 *
 * <p>Each producer owns the example of what it produces and can regenerate it: running the
 * tests with {@code -Droutewaste.contract.regenerate=true} rewrites
 * {@value #REQUEST_EXAMPLE} from the back-end serializer (the algorithm module does the same with
 * {@value #SOLUTION_EXAMPLE}). Each consumer is tested against the example of the other side.
 */
public final class ContractDocuments {

    /** System property with the contract folder (default {@value #DEFAULT_CONTRACT_DIR}). */
    public static final String CONTRACT_DIR_PROPERTY = "routewaste.contract.dir";
    /** System property that makes the tests rewrite the examples they produce. */
    public static final String REGENERATE_PROPERTY = "routewaste.contract.regenerate";
    /** AsyncAPI document. */
    public static final String ASYNCAPI = "asyncapi.yaml";
    /** JSON Schema of the request body. */
    public static final String REQUEST_SCHEMA = "schemas/algorithm-request.schema.json";
    /** JSON Schema of the solution body. */
    public static final String SOLUTION_SCHEMA = "schemas/algorithm-solution.schema.json";
    /** Request example, produced by the back-end serializer. */
    public static final String REQUEST_EXAMPLE = "examples/algorithm-request.example.json";
    /** Solution example, produced by the algorithm from the request example. */
    public static final String SOLUTION_EXAMPLE = "examples/algorithm-solution.example.json";
    /** AsyncAPI document of the demand prediction service. */
    public static final String DEMAND_ASYNCAPI = "demand-asyncapi.yaml";
    /** JSON Schema of the demand request body. */
    public static final String DEMAND_REQUEST_SCHEMA = "schemas/demand-request.schema.json";
    /** JSON Schema of the demand result body. */
    public static final String DEMAND_RESULT_SCHEMA = "schemas/demand-result.schema.json";
    /** Demand request example, produced by the back-end. */
    public static final String DEMAND_REQUEST_EXAMPLE = "examples/demand-request.example.json";
    /** Demand result example, produced by the demand worker from the request example. */
    public static final String DEMAND_RESULT_EXAMPLE = "examples/demand-result.example.json";

    private static final String DEFAULT_CONTRACT_DIR = "../contract";
    private static final String BYTE_ORDER_MARK = "\uFEFF";
    private static final String LINE_SEPARATOR = "\n";
    private static final String EMPTY = "";
    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());
    private static final JsonSchemaFactory SCHEMAS = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
    private static final String UTILITY_CLASS_INSTANTIATION = "This is a utility class and cannot be instantiated.";

    /**
     * Prevents instantiation of this utility class.
     */
    private ContractDocuments() {
        throw new UnsupportedOperationException(UTILITY_CLASS_INSTANTIATION);
    }

    /**
     * Resolves a file of the contract folder.
     *
     * @param relative path inside the contract folder
     * @return path
     */
    public static Path resolve(String relative) {
        return Path.of(System.getProperty(CONTRACT_DIR_PROPERTY, DEFAULT_CONTRACT_DIR)).resolve(relative);
    }

    /**
     * Reads the AsyncAPI document.
     *
     * @return document tree
     */
    public static JsonNode asyncApi() {
        return readYaml(ASYNCAPI);
    }

    /**
     * Reads the AsyncAPI document of the demand prediction service.
     *
     * @return document tree
     */
    public static JsonNode demandAsyncApi() {
        return readYaml(DEMAND_ASYNCAPI);
    }

    /**
     * Reads a YAML file of the contract folder.
     *
     * @param relative path inside the contract folder
     * @return document tree
     */
    private static JsonNode readYaml(String relative) {
        try (InputStream input = Files.newInputStream(resolve(relative))) {
            return YAML.readTree(input);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Reads a JSON file of the contract folder.
     *
     * @param relative path inside the contract folder
     * @return document tree
     */
    public static JsonNode readJson(String relative) {
        return parse(readText(resolve(relative)));
    }

    /**
     * Reads a text file (UTF-8, optional byte order mark).
     *
     * @param path file
     * @return text without byte order mark
     */
    public static String readText(Path path) {
        try {
            String text = Files.readString(path, StandardCharsets.UTF_8);
            return text.startsWith(BYTE_ORDER_MARK) ? text.substring(BYTE_ORDER_MARK.length()) : text;
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Parses a JSON document.
     *
     * @param json JSON text
     * @return document tree
     */
    public static JsonNode parse(String json) {
        try {
            return JSON.readTree(json);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Validates a document against a schema of the contract.
     *
     * @param schema   schema path inside the contract folder
     * @param document document
     * @return validation errors (empty when valid)
     */
    public static Set<String> validate(String schema, JsonNode document) {
        JsonSchema jsonSchema = SCHEMAS.getSchema(readJson(schema));
        Set<String> errors = new TreeSet<>();
        for (ValidationMessage message : jsonSchema.validate(document)) {
            errors.add(message.getMessage());
        }
        return errors;
    }

    /**
     * Tells whether the tests must rewrite the examples they produce.
     *
     * @return true when {@value #REGENERATE_PROPERTY} is true
     */
    public static boolean regenerate() {
        return Boolean.getBoolean(REGENERATE_PROPERTY);
    }

    /**
     * Writes an example, pretty-printed.
     *
     * @param relative path inside the contract folder
     * @param json     JSON text
     */
    public static void write(String relative, String json) {
        try {
            String pretty = JSON.writeValueAsString(parse(json)).replace(System.lineSeparator(), LINE_SEPARATOR);
            Files.writeString(resolve(relative), pretty + LINE_SEPARATOR, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Returns the text of a node, or an empty string when it is missing.
     *
     * @param node node
     * @return text
     */
    public static String text(JsonNode node) {
        return node == null || node.isMissingNode() || node.isNull() ? EMPTY : node.asText();
    }
}
