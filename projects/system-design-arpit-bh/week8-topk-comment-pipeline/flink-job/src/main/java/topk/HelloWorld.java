package topk;

public class HelloWorld {
    public static void main(String[] args) {
        int version = Runtime.version().feature();

        // Java alone would also run this on newer versions, so we check it here.
        if (version != 17) {
            System.err.println("This program needs Java 17, but it is running on Java " + version);
            System.exit(1);
        }

        System.out.println("Hello, World! " + System.getProperty("java.version"));
    }
}
