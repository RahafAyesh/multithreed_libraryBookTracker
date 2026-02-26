import java.io.*;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

public class LibraryBookTracker {

    static int validProcessed = 0;
    static int searchResults = 0;
    static int booksAdded = 0;
    static int errors = 0;

    static final String HEADER_FMT = "%-30s %-20s %-15s %5s%n";
    static final String ROW_FMT    = "%-30s %-20s %-15s %5d%n";

    public static void main(String[] args) {

        Path catalogPath = null;
        Path logPath = null;

        try {
            if (args.length < 2) {
                throw new InvalidOperationException("Usage: java LibraryBookTracker <catalogFile.txt> <operationArgument>");
            }

            catalogPath = Paths.get(args[0]);
            logPath = (catalogPath.getParent() == null)
                    ? Paths.get("errors.log")
                    : catalogPath.getParent().resolve("errors.log");

            if (!catalogPath.getFileName().toString().endsWith(".txt")) {
                throw new InvalidFileNameException("First argument must end with .txt");
            }

            if (catalogPath.getParent() != null && !Files.exists(catalogPath.getParent())) {
                Files.createDirectories(catalogPath.getParent());
            }
            if (!Files.exists(catalogPath)) {
                Files.createFile(catalogPath);
            }

            String op = args[1];

            
            // Shared list to hold catalog lines read by thread 1 and processed by thread 2
        
            List<String> sharedCatalog = Collections.synchronizedList(new ArrayList<>());

            
            // Thread 1: Read catalog file into shared list
            
            Thread fileThread = new Thread(new FileReaderThread(catalogPath, sharedCatalog));

            //Thread2: process the operation (search or add) using the shared list
            Thread opThread = new Thread(new OperationAnalyzerThread(sharedCatalog, op, catalogPath, logPath));

            fileThread.start();
            fileThread.join();   // Wait for thread 1

            opThread.start();
            opThread.join();     // Wait for thread 2

            System.out.println("Number of valid records processed: " + validProcessed);
            System.out.println("Number of search results: " + searchResults);
            System.out.println("Number of books added: " + booksAdded);
            System.out.println("Number of errors encountered: " + errors);

        } catch (Exception ex) {
            errors++;
            try { log(Paths.get("errors.log"), "UNEXPECTED", ex); } catch (Exception ignore) {}
            System.out.println("Number of valid records processed: 0");
            System.out.println("Number of search results: 0");
            System.out.println("Number of books added: 0");
            System.out.println("Number of errors encountered: " + errors);

        } finally {
            System.out.println("Thank you for using the Library Book Tracker.");
        }
    }

   
    // THREAD 1 — Read catalog file into shared list

    static class FileReaderThread implements Runnable {
        private Path catalogPath;
        private List<String> catalog;

        FileReaderThread(Path catalogPath, List<String> catalog) {
            this.catalogPath = catalogPath;
            this.catalog = catalog;
        }

        @Override
        public void run() {
            try (BufferedReader br = Files.newBufferedReader(catalogPath)) 
            
            { 
                String line;
                while ((line = br.readLine()) != null) {
                    catalog.add(line);
                }

                
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    
    // thread 2 — prosses the operation (search or add) using the shared list
   

    static class OperationAnalyzerThread implements Runnable {
        private List<String> catalog;
        private String op;
        private Path catalogPath;
        private Path logPath;

        OperationAnalyzerThread(List<String> catalog, String op, Path catalogPath, Path logPath) {
            this.catalog = catalog;
            this.op = op;
            this.catalogPath = catalogPath;
            this.logPath = logPath;
        }

        @Override
        public void run() {
            try {
                System.out.println("Start analyzing operation: " );
                if (looksLikeAdd(op)) {
                    String[] f = parseAndValidate(op);
                    appendLine(catalogPath, op);
                    booksAdded = 1;

                    printHeader();
                    System.out.printf(ROW_FMT, f[0], f[1], f[2], Integer.parseInt(f[3]));

                } else if (is13Digits(op)) {
                    searchByIsbn();

                } else {
                    if (op.trim().isEmpty()) {
                        InvalidOperationException ex = new InvalidOperationException("Title keyword is empty");
                        errors++;
                        log(logPath, op, ex);
                    } else {
                        searchByTitle();
                    }
                }
                System.out.println("Finished analyzing operation");

            } catch (Exception e) {
                e.printStackTrace();
            }
        }

        private void searchByIsbn() throws IOException {
            boolean printedHeader = false;

            for (String line : catalog) {
                if (line.trim().isEmpty()) continue;

                try {
                    String[] f = parseAndValidate(line);
                    validProcessed++;

                    if (f[2].equals(op)) {
                        if (!printedHeader) {
                            printHeader();
                            printedHeader = true;
                        }
                        searchResults++;
                        System.out.printf(ROW_FMT, f[0], f[1], f[2], Integer.parseInt(f[3]));
                    }
                } catch (MalformedBookEntryException ex) {
                    errors++;
                    log(logPath, line, ex);
                }
            }
        }

        private void searchByTitle() throws IOException {
            boolean printedHeader = false;
            String key = op.toLowerCase();

            for (String line : catalog) {
                if (line.trim().isEmpty()) continue;

                try {
                    String[] f = parseAndValidate(line);
                    validProcessed++;

                    if (f[0].toLowerCase().contains(key)) {
                        if (!printedHeader) {
                            printHeader();
                            printedHeader = true;
                        }
                        searchResults++;
                        System.out.printf(ROW_FMT, f[0], f[1], f[2], Integer.parseInt(f[3]));
                    }
                } catch (MalformedBookEntryException ex) {
                    errors++;
                    log(logPath, line, ex);
                }
            }
        }
    }

    // ============================================================
    // ORIGINAL METHODS (UNCHANGED)
    // ============================================================

    static String[] parseAndValidate(String line) throws MalformedBookEntryException {
        String[] p = line.split(":", -1);
        if (p.length != 4) throw new MalformedBookEntryException("Line must have 4 fields (Title:Author:ISBN:Copies)");

        String title = p[0].trim();
        String author = p[1].trim();
        String isbn = p[2].trim();
        String copiesStr = p[3].trim();

        if (title.isEmpty()) throw new MalformedBookEntryException("Title is empty");
        if (author.isEmpty()) throw new MalformedBookEntryException("Author is empty");
        if (!is13Digits(isbn)) throw new MalformedBookEntryException("ISBN must be 13 digits");

        int copies;
        try {
            copies = Integer.parseInt(copiesStr);
        } catch (NumberFormatException e) {
            throw new MalformedBookEntryException("Copies is not an integer");
        }
        if (copies <= 0) throw new MalformedBookEntryException("Copies must be greater than 0");

        return new String[]{title, author, isbn, String.valueOf(copies)};
    }

    static boolean looksLikeAdd(String op) {
        return op != null && op.split(":", -1).length == 4;
    }

    static boolean is13Digits(String s) {
        if (s == null || s.length() != 13) return false;
        for (int i = 0; i < 13; i++) if (!Character.isDigit(s.charAt(i))) return false;
        return true;
    }

    static void printHeader() {
        System.out.printf(HEADER_FMT, "Title", "Author", "ISBN", "Copies");
    }

    static void appendLine(Path file, String line) throws IOException {
        try (BufferedWriter bw = Files.newBufferedWriter(file, StandardOpenOption.APPEND)) {
            bw.write(line);
            bw.newLine();
        }
    }

    static void log(Path logFile, String offendingText, Exception ex) throws IOException {
        String ts = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        String msg = "[" + ts + "] INVALID LINE: \"" + offendingText + "\" - "
                + ex.getClass().getSimpleName() + ": " + ex.getMessage();

        if (logFile.getParent() != null && !Files.exists(logFile.getParent())) {
            Files.createDirectories(logFile.getParent());
        }

        try (BufferedWriter bw = Files.newBufferedWriter(logFile,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
            bw.write(msg);
            bw.newLine();
        }
    }
}