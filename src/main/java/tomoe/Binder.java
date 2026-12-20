package tomoe;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static tomoe.Inventory.Issue;
import static tomoe.Inventory.Item;

record Binder(String version, String creator, List<Item> items, boolean complete) {
    static Binder read(InputStream input, String filename, List<Issue> issues)
            throws IOException, ScanFailure {
        Element project;
        try {
            var factory = DocumentBuilderFactory.newDefaultInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setAttribute("jdk.xml.maxElementDepth", "512");
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            var parser = factory.newDocumentBuilder();
            parser.setErrorHandler(new DefaultHandler());
            project = parser.parse(input).getDocumentElement();
        } catch (SAXParseException e) {
            throw new ScanFailure("Invalid or prohibited binder XML at line " + e.getLineNumber()
                    + ", column " + e.getColumnNumber() + ". DTDs are prohibited.");
        } catch (SAXException | ParserConfigurationException e) {
            throw new ScanFailure("Could not parse the binder with external XML resources disabled.");
        }
        if (!project.getTagName().equals("ScrivenerProject")) {
            throw new ScanFailure("Expected a ScrivenerProject XML root.");
        }
        String version = attribute(project, "Version");
        if (version != null && !version.matches("2(\\.[0-9]+)*")) {
            throw new ScanFailure("Unsupported project format. Expected Scrivener 3 (2.x binder XML).");
        }
        var binders = children(project, "Binder");
        if (binders.size() != 1) throw new ScanFailure("Expected exactly one project Binder.");
        var items = new ArrayList<Item>();
        boolean complete = walk(binders.getFirst(), null, items, issues, filename);
        return new Binder(version, attribute(project, "Creator"), items, complete);
    }

    private static boolean walk(Element container, Integer parentKey, List<Item> items,
                             List<Issue> issues, String filename) throws ScanFailure {
        int position = 0;
        boolean complete = true;
        for (Node node = container.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (!(node instanceof Element entry)) continue;
            if (!entry.getTagName().equals("BinderItem")) {
                complete = false;
                issues.add(new Issue("Skipped unexpected element in the binder hierarchy.", parentKey, filename));
                continue;
            }
            int key = items.size() + 1;
            String id = attribute(entry, "UUID");
            if (id == null) id = attribute(entry, "ID");
            if (id == null) {
                issues.add(new Issue("Missing native ID. Data association is unavailable.", key, filename));
            } else if (id.equals(".") || id.equals("..") || id.contains("/") || id.contains("\\")
                    || id.matches("^[A-Za-z]:.*") || id.chars().anyMatch(Character::isISOControl)) {
                issues.add(new Issue("Unsafe native ID omitted. Data association is unavailable.", key, filename));
                id = null;
            }
            var titles = children(entry, "Title");
            String title = titles.isEmpty() ? null : titles.getFirst().getTextContent();
            items.add(new Item(key, id, parentKey, position++, attribute(entry, "Type"), title,
                    new ArrayList<>()));
            var subtrees = children(entry, "Children");
            if (subtrees.size() > 1 || !children(entry, "BinderItem").isEmpty()) {
                throw new ScanFailure("Unsupported child hierarchy at binder item #" + key + ".");
            }
            if (!subtrees.isEmpty()) complete &= walk(subtrees.getFirst(), key, items, issues, filename);
        }
        return complete;
    }

    private static List<Element> children(Element parent, String tag) {
        var matches = new ArrayList<Element>();
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element element && element.getTagName().equals(tag)) matches.add(element);
        }
        return matches;
    }

    private static String attribute(Element element, String name) {
        String value = element.getAttribute(name);
        return value.isBlank() ? null : value;
    }
}
