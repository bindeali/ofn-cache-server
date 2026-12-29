package cz.data.gov.ofn.cacheserver.main;

import com.apicatalog.jsonld.JsonLdOptions;
import org.apache.jena.query.Dataset;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.RiotException;
import org.apache.jena.riot.system.jsonld.TitaniumJsonLdOptions;
import org.apache.jena.vocabulary.OWL;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.SKOS;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;

final class VocabularyLoader {
    private static final Logger LOG = LoggerFactory.getLogger(VocabularyLoader.class);
    private static final int MAX_DEPTH = 16;
    private static final int MAX_ENTRIES = 4096;
    private static final int MAX_FILE_BYTES = 8 * 1024 * 1024;
    private static final int MAX_TOTAL_BYTES = 64 * 1024 * 1024;

    private VocabularyLoader() {
    }

    static void load(Path directory, Dataset dataset) throws IOException {
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Expected a vocabulary directory at " + directory.toAbsolutePath());
        }
        Path root = directory.toRealPath();
        try (var paths = Files.walk(root, MAX_DEPTH)) {
            var entries = paths.limit(MAX_ENTRIES + 1L).sorted().toList();
            if (entries.size() > MAX_ENTRIES) {
                throw new IOException("Vocabulary directory exceeds " + MAX_ENTRIES + " entries");
            }
            int remainingBytes = MAX_TOTAL_BYTES;
            for (Path file : entries) {
                String name = file.getFileName().toString();
                if ((!name.endsWith(".ttl") && !name.endsWith(".jsonld"))
                        || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }

                int limit = Math.min(MAX_FILE_BYTES, remainingBytes);
                try {
                    byte[] content = readFile(root, file, limit);
                    remainingBytes -= content.length;
                    addVocabulary(dataset, file, content, name.endsWith(".ttl") ? Lang.TURTLE : Lang.JSONLD);
                } catch (IOException | RiotException e) {
                    LOG.warn("Skipping vocabulary {}: {}", root.relativize(file), e.getMessage());
                }
            }
        }
    }

    private static byte[] readFile(Path root, Path file, int limit) throws IOException {
        Path resolved = file.toRealPath();
        if (!resolved.equals(file) || !resolved.startsWith(root)) {
            throw new IOException("Vocabulary path traverses a link");
        }
        if (Files.size(file) > limit) {
            throw new IOException("Vocabulary exceeds remaining input size limit of " + limit + " bytes");
        }
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] content = input.readNBytes(limit + 1);
            if (content.length > limit) {
                throw new IOException("Vocabulary exceeds remaining input size limit of " + limit + " bytes");
            }
            return content;
        }
    }

    private static void addVocabulary(Dataset dataset, Path file, byte[] content, Lang lang) {
        Model model = ModelFactory.createDefaultModel();
        var jsonLd = new JsonLdOptions(new OfnContextLoader());
        jsonLd.setTimeout(Duration.ofSeconds(10));
        RDFParser.create()
                .source(new ByteArrayInputStream(content))
                .base(file.toUri().toString())
                .lang(lang)
                .set(TitaniumJsonLdOptions.JSONLD_OPTIONS, jsonLd)
                .parse(model);

        String graphName = findGraphName(model, OWL.Ontology);
        if (graphName == null) {
            graphName = findGraphName(model, SKOS.ConceptScheme);
        }
        if (graphName == null || dataset.containsNamedModel(graphName)) {
            LOG.warn("Skipping vocabulary {} with a missing or duplicate graph IRI", file.getFileName());
            return;
        }
        dataset.addNamedModel(graphName, model);
    }

    private static String findGraphName(Model model, Resource type) {
        var resources = model.listResourcesWithProperty(RDF.type, type);
        try {
            String name = null;
            while (resources.hasNext()) {
                Resource resource = resources.nextResource();
                if (resource.isURIResource()) {
                    String uri = resource.getURI();
                    if (name != null && !name.equals(uri)) {
                        throw new RiotException("Vocabulary contains multiple graph IRIs for " + type.getLocalName());
                    }
                    name = uri;
                }
            }
            return name;
        } finally {
            resources.close();
        }
    }
}
