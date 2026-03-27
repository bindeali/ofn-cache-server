package cz.data.gov.ofn.cacheserver.main;

import org.apache.commons.io.FilenameUtils;
import org.apache.jena.fuseki.main.FusekiServer;
import org.apache.jena.fuseki.system.FusekiLogging;
import org.apache.jena.query.Dataset;
import org.apache.jena.query.DatasetFactory;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ResIterator;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.SKOS;

import java.io.File;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

public class AppEntry {
    public static void main(String[] args) {
        List<String> rdfExtensions = Arrays.asList("ttl", "jsonld");
        String folderPath = System.getenv("VOCABULARY_HOME");
        File folder = new File(folderPath);
        Dataset ds = DatasetFactory.create();
        for (final File file : Objects.requireNonNull(folder.listFiles())) {
            String extension = FilenameUtils.getExtension(file.getAbsolutePath());
            if (rdfExtensions.stream().noneMatch(a -> Objects.equals(a, extension))) continue;
            Model model = RDFDataMgr.loadModel(file.getAbsolutePath());
            ResIterator resIterator = model.listResourcesWithProperty(RDF.type, SKOS.ConceptScheme);
            String graphName = "";
            while (resIterator.hasNext()) {
                Resource resource = resIterator.nextResource();
                graphName = resource.getURI();
            }
            if (graphName.isEmpty()) {
                System.out.println("Vocabulary not found in " + file.getName());
                continue;
            }
            ds.addNamedModel(graphName, model);
        }
        ds.setDefaultModel(ds.getUnionModel());
        FusekiLogging.setLogging();
        FusekiServer server = FusekiServer.create()
                .add("/ds", ds, false)
                .enableCors(true)
                .build();
        server.start();
        System.out.println("Server started");
        System.out.println("Available vocabularies:");
        Iterator<Resource> it = ds.listModelNames();
        while (it.hasNext()) System.out.println(it.next().getURI());
    }
}
