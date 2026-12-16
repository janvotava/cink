package cz.cink.eet;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * A small XML tree that can only be written as Exclusive XML Canonicalization 1.0
 * (https://www.w3.org/TR/xml-exc-c14n/). Any part of the tree can therefore be hashed and signed as it is.
 */
final class Xml {
    private static final Map<String, String> NAMESPACES = new HashMap<String, String>();

    static {
        String oasis = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-";
        NAMESPACES.put("s", "http://schemas.xmlsoap.org/soap/envelope/");
        NAMESPACES.put("v4", "http://fs.gov.cz/eet/schema/v4");
        NAMESPACES.put("ds", "http://www.w3.org/2000/09/xmldsig#");
        NAMESPACES.put("wsse", oasis + "secext-1.0.xsd");
        NAMESPACES.put("wsu", oasis + "utility-1.0.xsd");
    }

    private final String name;
    /** Keyed by namespace and local name, which is the canonical order of attributes. */
    private final Map<String, String[]> attributes = new TreeMap<String, String[]>();
    private final List<Object> content = new ArrayList<Object>();

    Xml(String name, Object... content) {
        this.name = name;
        for (Object o : content) this.content.add(o);
    }

    Xml with(String attribute, String value) {
        String prefix = prefix(attribute);
        String namespace = prefix.isEmpty() ? "" : NAMESPACES.get(prefix);
        attributes.put(namespace + ' ' + attribute.substring(attribute.indexOf(':') + 1),
                new String[] {attribute, value});
        return this;
    }

    /** Canonical form of this element as if it were a document of its own. */
    @Override
    public String toString() {
        return inside();
    }

    /** Canonical form inside a parent that already declares the given prefixes. */
    String inside(String... declared) {
        StringBuilder out = new StringBuilder();
        write(out, java.util.Arrays.asList(declared));
        return out.toString();
    }

    private void write(StringBuilder out, Collection<String> declared) {
        // Only prefixes used right here are declared, and only where no ancestor has done it.
        TreeSet<String> missing = new TreeSet<String>();
        missing.add(prefix(name));
        for (String[] a : attributes.values()) if (!prefix(a[0]).isEmpty()) missing.add(prefix(a[0]));
        missing.removeAll(declared);
        TreeSet<String> known = new TreeSet<String>(declared);
        known.addAll(missing);

        out.append('<').append(name);
        for (String p : missing) attribute(out, "xmlns:" + p, NAMESPACES.get(p));
        for (String[] a : attributes.values()) attribute(out, a[0], a[1]);
        out.append('>');
        for (Object o : content) {
            if (o instanceof Xml) ((Xml) o).write(out, known);
            else if (o instanceof Raw) out.append(((Raw) o).xml);
            else out.append(o.toString().replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                    .replace("\r", "&#xD;"));
        }
        out.append("</").append(name).append('>');
    }

    private static void attribute(StringBuilder out, String name, String value) {
        out.append(' ').append(name).append("=\"").append(value.replace("&", "&amp;").replace("<", "&lt;")
                .replace("\"", "&quot;").replace("\t", "&#x9;").replace("\n", "&#xA;").replace("\r", "&#xD;"))
                .append('"');
    }

    private static String prefix(String name) {
        return name.substring(0, Math.max(0, name.indexOf(':')));
    }

    /** XML that is already canonical in the place where it is used. */
    static final class Raw {
        private final String xml;

        Raw(String xml) {
            this.xml = xml;
        }
    }
}
