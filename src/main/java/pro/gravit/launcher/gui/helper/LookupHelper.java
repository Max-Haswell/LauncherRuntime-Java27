package pro.gravit.launcher.gui.helper;

import javafx.scene.Node;
import javafx.scene.Parent;

import java.util.Optional;

public class LookupHelper {
    @SuppressWarnings("unchecked")
    public static <T extends Node> T lookup(Node node, String... names) {
        Node current = node;
        if (current == null) throw new NullPointerException();
        for (int i = 0; i < names.length; ++i) {
            Node searchRoot = current;
            // Prefer the actual Node.id over CSS lookup. CSS lookup is dependent on JavaFX
            // stylesheet/CSS-pulse state and has intermittently missed FXML ids during scene
            // initialization (notably #output in the console/debug screens).
            current = names[i].startsWith("#") ? findById(searchRoot, names[i].substring(1)) : null;
            if (current == null) current = searchRoot.lookup(names[i]);
            if (current == null) throw new LookupException(names, i);
        }
        return (T) current;
    }

    private static Node findById(Node node, String id) {
        if (node == null) return null;
        if (id.equals(node.getId())) return node;
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                Node match = findById(child, id);
                if (match != null) return match;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    public static <T extends Node> Optional<T> lookupIfPossible(Node node, String... names) {
        Node current = node;
        if (current == null) {
            return Optional.empty();
        }
        for (String name : names) {
            Node searchRoot = current;
            current = name.startsWith("#") ? findById(searchRoot, name.substring(1)) : null;
            if (current == null) current = searchRoot.lookup(name);
            if (current == null) return Optional.empty();
        }
        return Optional.of((T) current);
    }

    public static class Point2D {
        public double x;
        public double y;

        public Point2D(double x, double y) {
            this.x = x;
            this.y = y;
        }

    }

    public static <T extends Node> Point2D getAbsoluteCords(Node child, Node parent) {
        Point2D point2D = new Point2D(0, 0);
        // Node current = child //Crash in runtime
        Parent current = (Parent) child;
        while (current != parent) {
            point2D.x += current.getLayoutX();
            point2D.y += current.getLayoutY();
            current = current.getParent();
            if (current == null) break;
        }
        return point2D;
    }

    public static class LookupException extends RuntimeException {

        public LookupException(String[] stackName, int positionFailed) {
            super(buildStack(stackName, positionFailed));
        }

        private static String buildStack(String[] args, int positionFailed) {
            StringBuilder stringBuilder = new StringBuilder("Lookup failed ");
            boolean first = true;
            for (int i = 0; i < args.length; ++i) {
                if (!first) stringBuilder.append("->");
                stringBuilder.append(args[i]);
                if (i == positionFailed) stringBuilder.append("(E)");
                first = false;
            }
            return stringBuilder.toString();
        }
    }
}
