import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {

    private static List<String> parseInput(String input) {

        List<String> tokens = new ArrayList<>();

        StringBuilder current = new StringBuilder();

        boolean inSingleQuote = false;

        for (int i = 0; i < input.length(); i++) {

            char c = input.charAt(i);

            if (c == '\'') {

                inSingleQuote = !inSingleQuote;

            } else if (Character.isWhitespace(c) && !inSingleQuote) {

                if (current.length() > 0) {

                    tokens.add(current.toString());

                    current.setLength(0);
                }

            } else {

                current.append(c);
            }
        }

        if (current.length() > 0) {

            tokens.add(current.toString());
        }

        return tokens;
    }

    public static void main(String[] args) throws IOException, InterruptedException {

        Scanner sc = new Scanner(System.in);

        File currentDirectory = new File(System.getProperty("user.dir"));

        while (true) {

            System.out.print("$ ");

            String input = sc.nextLine();

            List<String> parts = parseInput(input);

            if (parts.isEmpty()) {
                continue;
            }

            String command = parts.get(0);

            if (command.equals("exit")) {
                break;
            }

            if (command.equals("echo")) {

                if (parts.size() > 1) {

                    System.out.println(
                            String.join(" ", parts.subList(1, parts.size()))
                    );

                } else {

                    System.out.println();
                }

            } else if (command.equals("pwd")) {

                System.out.println(currentDirectory.getCanonicalPath());

            } else if (command.equals("cd")) {

                String dir = parts.get(1);

                File newDirectory;

                if (dir.equals("~")) {

                    newDirectory = new File(System.getenv("HOME"));

                } else if (dir.startsWith("/")) {

                    newDirectory = new File(dir);

                } else {

                    newDirectory = new File(currentDirectory, dir);
                }

                newDirectory = newDirectory.getCanonicalFile();

                if (newDirectory.exists() && newDirectory.isDirectory()) {

                    currentDirectory = newDirectory;

                } else {

                    System.out.println("cd: " + dir + ": No such file or directory");
                }

            } else if (command.equals("type")) {

                String cmd = parts.get(1);

                if (cmd.equals("echo")
                        || cmd.equals("exit")
                        || cmd.equals("type")
                        || cmd.equals("pwd")
                        || cmd.equals("cd")) {

                    System.out.println(cmd + " is a shell builtin");

                } else {

                    String[] directories =
                            System.getenv("PATH").split(File.pathSeparator);

                    boolean found = false;

                    for (String dir : directories) {

                        File file = new File(dir, cmd);

                        if (file.exists()
                                && file.isFile()
                                && file.canExecute()) {

                            System.out.println(
                                    cmd + " is " + file.getAbsolutePath()
                            );

                            found = true;

                            break;
                        }
                    }

                    if (!found) {

                        System.out.println(cmd + ": not found");
                    }
                }

            } else {

                String[] directories =
                        System.getenv("PATH").split(File.pathSeparator);

                boolean found = false;

                for (String dir : directories) {

                    File file = new File(dir, command);

                    if (file.exists()
                            && file.isFile()
                            && file.canExecute()) {

                        ProcessBuilder pb =
                                new ProcessBuilder(parts);

                        pb.directory(currentDirectory);

                        pb.inheritIO();

                        Process process = pb.start();

                        process.waitFor();

                        found = true;

                        break;
                    }
                }

                if (!found) {

                    System.out.println(command + ": command not found");
                }
            }
        }
    }
}