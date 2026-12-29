package cz.data.gov.ofn.cacheserver.main;

import org.apache.commons.io.FilenameUtils;
import org.apache.jena.fuseki.main.FusekiServer;
import org.apache.jena.fuseki.server.Operation;
import org.apache.jena.fuseki.system.FusekiLogging;
import org.apache.jena.query.Dataset;
import org.apache.jena.query.DatasetFactory;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ResIterator;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.vocabulary.OWL;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.SKOS;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

public class AppEntry {
    public static void main(String[] args) {
        List<String> rdfExtensions = Arrays.asList("ttl", "jsonld");
        File folder = new File("./vocabularies");
        List<File> files = new ArrayList<>(Objects.requireNonNull(Arrays.asList(folder.listFiles())));
        for (int i = 0; i < files.size(); i++) {
            File file = files.get(i);
            if (file.isDirectory())
                files.addAll(Arrays.asList(file.listFiles()));
        }
        Dataset ds = DatasetFactory.create();
        for (final File file : files) {
            String extension = FilenameUtils.getExtension(file.getAbsolutePath());
            if (rdfExtensions.stream().noneMatch(a -> Objects.equals(a, extension)))
                continue;
            Model model = RDFDataMgr.loadModel(file.getAbsolutePath());
            String graphName = "";
            ResIterator resIterator = model.listResourcesWithProperty(RDF.type, OWL.Ontology);
            while (resIterator.hasNext()) {
                Resource resource = resIterator.nextResource();
                graphName = resource.getURI();
            }
            if (graphName.isEmpty()) {
                resIterator = model.listResourcesWithProperty(RDF.type, SKOS.ConceptScheme);
                while (resIterator.hasNext()) {
                    Resource resource = resIterator.nextResource();
                    graphName = resource.getURI();
                }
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
                .port(3330)
                .addDataset("/sparql", ds.asDatasetGraph())
                .addOperation("/sparql", Operation.Query)
                .enableCors(true)
                .build();
        server.start();

        Iterator<Resource> it = ds.listModelNames();
        while (it.hasNext())
            System.out.println(it.next().getURI());
        System.out.println("Server started");
    }
}
