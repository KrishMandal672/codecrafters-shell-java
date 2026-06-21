import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Scanner;

public class Main {

    private static class RedirectInfo {

        boolean stdoutRedirect = false;

        boolean stderrRedirect = false;

        String stdoutFile = null;

        String stderrFile = null;
    }

    private static List<String> parseInput(String input) {

        List<String> tokens = new ArrayList<>();

        StringBuilder current = new StringBuilder();

        boolean inSingleQuote = false;

        boolean inDoubleQuote = false;

        for (int i = 0; i < input.length(); i++) {

            char c = input.charAt(i);

            if (c == '\\') {

                if (inSingleQuote) {

                    current.append(c);

                } else if (inDoubleQuote) {

                    if (i + 1 < input.length()) {

                        char next = input.charAt(i + 1);

                        if (next == '"' || next == '\\') {

                            current.append(next);

                            i++;

                        } else {

                            current.append('\\');
                        }

                    } else {

                        current.append('\\');
                    }

                } else {

                    if (i + 1 < input.length()) {

                        current.append(input.charAt(i + 1));

                        i++;

                    } else {

                        current.append('\\');
                    }
                }

            } else if (c == '\'' && !inDoubleQuote) {

                inSingleQuote = !inSingleQuote;

            } else if (c == '"' && !inSingleQuote) {

                inDoubleQuote = !inDoubleQuote;

            } else if (Character.isWhitespace(c)
                    && !inSingleQuote
                    && !inDoubleQuote) {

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

    private static boolean isBuiltin(String cmd) {

        return cmd.equals("echo")
                || cmd.equals("exit")
                || cmd.equals("type")
                || cmd.equals("pwd")
                || cmd.equals("cd");
    }

    private static String findExecutable(String command) {

        String path = System.getenv("PATH");

        String[] directories = path.split(File.pathSeparator);

        for (String dir : directories) {

            File file = new File(dir, command);

            if (file.exists()
                    && file.isFile()
                    && file.canExecute()) {

                return file.getAbsolutePath();
            }
        }

        return null;
    }

    private static RedirectInfo getRedirectInfo(
            List<String> parts) {

        RedirectInfo info = new RedirectInfo();

        for (int i = 0; i < parts.size() - 1;) {

            String token = parts.get(i);

            if (token.equals(">")
                    || token.equals("1>")) {

                info.stdoutRedirect = true;

                info.stdoutFile = parts.get(i + 1);

                parts.remove(i + 1);

                parts.remove(i);

            } else if (token.equals("2>")) {

                info.stderrRedirect = true;

                info.stderrFile = parts.get(i + 1);

                parts.remove(i + 1);

                parts.remove(i);

            } else {

                i++;
            }
        }

        return info;
    }

    public static void main(String[] args)
            throws IOException,
            InterruptedException {

        Scanner sc = new Scanner(System.in);

        File currentDirectory = new File(
                System.getProperty(
                        "user.dir"));

        while (true) {

            System.out.print("$ ");

            if (!sc.hasNextLine()) {

                break;
            }

            String input = sc.nextLine();

            List<String> parts = parseInput(input);

            if (parts.isEmpty()) {

                continue;
            }

            RedirectInfo redirectInfo = getRedirectInfo(parts);

            String command = parts.get(0);

            int pipeIndex = parts.indexOf("|");
            if (pipeIndex != -1) {
                List<String> leftParts = new ArrayList<>(parts.subList(0, pipeIndex));
                List<String> rightParts = new ArrayList<>(parts.subList(pipeIndex + 1, parts.size()));

                if (leftParts.isEmpty() || rightParts.isEmpty()) {
                    continue;
                }

                if (findExecutable(leftParts.get(0)) == null) {
                    System.out.println(leftParts.get(0) + ": command not found");
                    continue;
                }

                if (findExecutable(rightParts.get(0)) == null) {
                    System.out.println(rightParts.get(0) + ": command not found");
                    continue;
                }

                ProcessBuilder pb1 = new ProcessBuilder(leftParts);
                ProcessBuilder pb2 = new ProcessBuilder(rightParts);

                pb1.directory(currentDirectory);
                pb2.directory(currentDirectory);

                pb1.environment().put("PATH", System.getenv("PATH"));
                pb2.environment().put("PATH", System.getenv("PATH"));

                pb1.redirectError(ProcessBuilder.Redirect.INHERIT);
                pb2.redirectError(ProcessBuilder.Redirect.INHERIT);
                pb2.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                pb2.redirectInput(ProcessBuilder.Redirect.PIPE);

                Process p1 = pb1.start();
                Process p2 = pb2.start();

                Thread pipeThread = new Thread(() -> {
                    try (java.io.InputStream in = p1.getInputStream();
                            java.io.OutputStream out = p2.getOutputStream()) {
                        byte[] buffer = new byte[8192];
                        int bytesRead;
                        while ((bytesRead = in.read(buffer)) != -1) {
                            out.write(buffer, 0, bytesRead);
                            out.flush();
                        }
                    } catch (IOException ignored) {
                    }
                });

                pipeThread.start();
                p2.waitFor();
                if (p1.isAlive()) {
                    p1.destroy();
                }
                pipeThread.join();
                if (p1.isAlive()) {
                    p1.waitFor();
                }
                continue;
            }

            if (command.equals("exit")) {

                int exitCode = 0;

                if (parts.size() > 1) {

                    try {

                        exitCode = Integer.parseInt(
                                parts.get(1));

                    } catch (NumberFormatException ignored) {
                    }
                }

                System.exit(exitCode);

            } else if (command.equals("echo")) {

                PrintStream output = System.out;

                if (redirectInfo.stdoutRedirect) {

                    output = new PrintStream(
                            new FileOutputStream(
                                    redirectInfo.stdoutFile));
                }

                if (parts.size() > 1) {

                    output.println(
                            String.join(
                                    " ",
                                    parts.subList(
                                            1,
                                            parts.size())));

                } else {

                    output.println();
                }

                if (redirectInfo.stdoutRedirect) {

                    output.close();
                }

                if (redirectInfo.stderrRedirect) {

                    new PrintStream(
                            new FileOutputStream(
                                    redirectInfo.stderrFile))
                            .close();
                }

            } else if (command.equals("pwd")) {

                System.out.println(
                        currentDirectory
                                .getCanonicalPath());

            } else if (command.equals("cd")) {

                if (parts.size() < 2) {

                    continue;
                }

                String dir = parts.get(1);

                File newDirectory;

                if (dir.equals("~")) {

                    newDirectory = new File(
                            System.getenv(
                                    "HOME"));

                } else if (dir.startsWith("/")) {

                    newDirectory = new File(dir);

                } else {

                    newDirectory = new File(
                            currentDirectory,
                            dir);
                }

                newDirectory = newDirectory
                        .getCanonicalFile();

                if (newDirectory.exists()
                        && newDirectory.isDirectory()) {

                    currentDirectory = newDirectory;

                } else {

                    System.out.println(
                            "cd: "
                                    + dir
                                    + ": No such file or directory");
                }

            } else if (command.equals("type")) {

                if (parts.size() < 2) {

                    continue;
                }

                String cmd = parts.get(1);

                if (isBuiltin(cmd)) {

                    System.out.println(
                            cmd
                                    + " is a shell builtin");

                } else {

                    String executable = findExecutable(cmd);

                    if (executable != null) {

                        System.out.println(
                                cmd
                                        + " is "
                                        + executable);

                    } else {

                        System.out.println(
                                cmd
                                        + ": not found");
                    }
                }

            } else {

                String executable = findExecutable(
                        command);

                if (executable == null) {

                    System.out.println(
                            command
                                    + ": command not found");

                    continue;
                }

                ProcessBuilder pb = new ProcessBuilder(
                        parts);

                pb.directory(
                        currentDirectory);

                pb.environment().put(
                        "PATH",
                        System.getenv(
                                "PATH"));

                if (redirectInfo.stdoutRedirect) {

                    pb.redirectOutput(
                            new File(
                                    redirectInfo.stdoutFile));

                } else {

                    pb.redirectOutput(
                            ProcessBuilder.Redirect.INHERIT);
                }

                if (redirectInfo.stderrRedirect) {

                    pb.redirectError(
                            new File(
                                    redirectInfo.stderrFile));

                } else {

                    pb.redirectError(
                            ProcessBuilder.Redirect.INHERIT);
                }

                Process process = pb.start();

                process.waitFor();
            }
        }
    }
}