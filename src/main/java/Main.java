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
        boolean stdoutAppend = false;
        boolean stderrRedirect = false;
        boolean stderrAppend = false;
        String stdoutFile = null;
        String stderrFile = null;
    }

    private static class Job {
        int id;
        Process process;
        String command;

        Job(int id, Process process, String command) {
            this.id = id;
            this.process = process;
            this.command = command;
        }
    }

    private static final List<Job> jobs = new ArrayList<>();

    private static List<String> parseInput(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inSingleQuote = false;
        boolean inDoubleQuote = false;
        boolean escaped = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            if (escaped) {
                current.append(c);
                escaped = false;
                continue;
            }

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
            } else if (Character.isWhitespace(c) && !inSingleQuote && !inDoubleQuote) {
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
                || cmd.equals("cd")
                || cmd.equals("jobs");
    }

    private static String findExecutable(String command, File currentDirectory) {
        if (command.contains(File.separator)) {
            File file = new File(command);
            if (!file.isAbsolute()) {
                file = new File(currentDirectory, command);
            }
            if (file.exists() && file.isFile() && file.canExecute()) {
                return file.getAbsolutePath();
            }
            return null;
        }

        String path = System.getenv("PATH");
        if (path == null) {
            return null;
        }

        String[] directories = path.split(File.pathSeparator);
        for (String dir : directories) {
            File file = new File(dir, command);
            if (file.exists() && file.isFile() && file.canExecute()) {
                return file.getAbsolutePath();
            }
        }

        return null;
    }

    private static String findExecutable(String command) {
        return findExecutable(command, new File(System.getProperty("user.dir")));
    }

    private static RedirectInfo getRedirectInfo(List<String> parts) {
        RedirectInfo info = new RedirectInfo();

        for (int i = 0; i < parts.size() - 1;) {
            String token = parts.get(i);

            if (token.equals(">") || token.equals("1>")) {
                info.stdoutRedirect = true;
                info.stdoutAppend = false;
                info.stdoutFile = parts.get(i + 1);
                parts.remove(i + 1);
                parts.remove(i);
            } else if (token.equals(">>") || token.equals("1>>")) {
                info.stdoutRedirect = true;
                info.stdoutAppend = true;
                info.stdoutFile = parts.get(i + 1);
                parts.remove(i + 1);
                parts.remove(i);
            } else if (token.equals("2>")) {
                info.stderrRedirect = true;
                info.stderrAppend = false;
                info.stderrFile = parts.get(i + 1);
                parts.remove(i + 1);
                parts.remove(i);
            } else if (token.equals("2>>")) {
                info.stderrRedirect = true;
                info.stderrAppend = true;
                info.stderrFile = parts.get(i + 1);
                parts.remove(i + 1);
                parts.remove(i);
            } else {
                i++;
            }
        }

        return info;
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        if (closeable != null) {
            try {
                closeable.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static Thread startStreamCopyThread(java.io.InputStream in, java.io.OutputStream out, boolean closeOutput) {
        Thread thread = new Thread(() -> {
            try (java.io.InputStream input = in; java.io.OutputStream output = out) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    output.write(buffer, 0, read);
                    output.flush();
                }
            } catch (IOException ignored) {
            } finally {
                if (closeOutput) {
                    closeQuietly(out);
                }
            }
        });
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private static Process startExternalProcess(List<String> parts, File currentDirectory, java.io.InputStream stdin,
            java.io.OutputStream stdout)
            throws IOException {
        ProcessBuilder pb = new ProcessBuilder(parts);
        pb.directory(currentDirectory);
        pb.environment().put("PATH", System.getenv("PATH"));

        if (stdin == null) {
            pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
        } else {
            pb.redirectInput(ProcessBuilder.Redirect.PIPE);
        }

        if (stdout == null) {
            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
        } else {
            pb.redirectOutput(ProcessBuilder.Redirect.PIPE);
        }

        pb.redirectError(ProcessBuilder.Redirect.INHERIT);

        Process process = pb.start();

        if (stdin != null) {
            startStreamCopyThread(stdin, process.getOutputStream(), true);
        }
        if (stdout != null) {
            startStreamCopyThread(process.getInputStream(), stdout, true);
        }

        return process;
    }

    private static void executeBuiltin(List<String> parts, java.io.InputStream stdin, java.io.OutputStream stdout,
            java.io.OutputStream stderr, File currentDirectory)
            throws IOException {
        PrintStream out = new PrintStream(stdout, true);
        PrintStream err = new PrintStream(stderr, true);
        String command = parts.get(0);

        if (command.equals("echo")) {
            if (parts.size() > 1) {
                out.println(String.join(" ", parts.subList(1, parts.size())));
            } else {
                out.println();
            }
        } else if (command.equals("pwd")) {
            out.println(currentDirectory.getCanonicalPath());
        } else if (command.equals("cd")) {
            if (parts.size() < 2) {
                return;
            }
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
                // In a pipeline, cd runs in the current thread or a subshell.
                currentDirectory = newDirectory;
            } else {
                out.println("cd: " + dir + ": No such file or directory");
            }
        } else if (command.equals("type")) {
            if (parts.size() < 2) {
                return;
            }
            String cmd = parts.get(1);
            if (isBuiltin(cmd)) {
                out.println(cmd + " is a shell builtin");
            } else {
                String executable = findExecutable(cmd, currentDirectory);
                if (executable != null) {
                    out.println(cmd + " is " + executable);
                } else {
                    out.println(cmd + ": not found");
                }
            }
        } else if (command.equals("jobs")) {
            int lastJobIndex = -1;
            int previousJobIndex = -1;
            for (int i = 0; i < jobs.size(); i++) {
                previousJobIndex = lastJobIndex;
                lastJobIndex = i;
            }
            for (int i = 0; i < jobs.size(); i++) {
                Job job = jobs.get(i);
                boolean alive = job.process.isAlive();
                String marker = " ";
                if (i == lastJobIndex) {
                    marker = "+";
                } else if (i == previousJobIndex) {
                    marker = "-";
                }
                String status = String.format("%-24s", alive ? "Running" : "Done");
                String commandText = job.command;
                if (!alive && commandText.endsWith("&")) {
                    commandText = commandText.substring(0, commandText.length() - 1).trim();
                }
                out.println("[" + job.id + "]" + marker + "  " + status + commandText);
            }
            jobs.removeIf(job -> !job.process.isAlive());
        }
    }

    private static int nextJobNumber() {
        int next = 1;
        while (true) {
            boolean found = false;
            for (Job job : jobs) {
                if (job.id == next) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                return next;
            }
            next++;
        }
    }

    private static void reapAndPrintDoneOnly() {
        if (jobs.isEmpty()) {
            return;
        }

        int lastJobIndex = -1;
        int previousJobIndex = -1;
        for (int i = 0; i < jobs.size(); i++) {
            previousJobIndex = lastJobIndex;
            lastJobIndex = i;
        }

        List<Integer> doneIndices = new ArrayList<>();
        for (int i = 0; i < jobs.size(); i++) {
            if (!jobs.get(i).process.isAlive()) {
                doneIndices.add(i);
            }
        }

        if (doneIndices.isEmpty()) {
            return;
        }

        for (int idx : doneIndices) {
            Job job = jobs.get(idx);
            String marker = " ";
            if (idx == lastJobIndex) {
                marker = "+";
            } else if (idx == previousJobIndex) {
                marker = "-";
            }
            String status = String.format("%-24s", "Done");
            String commandText = job.command;
            if (commandText.endsWith("&")) {
                commandText = commandText.substring(0, commandText.length() - 1).trim();
            }
            System.out.println("[" + job.id + "]" + marker + "  " + status + commandText);
        }

        jobs.removeIf(job -> !job.process.isAlive());
    }

    public static void main(String[] args)
            throws IOException,
            InterruptedException {
        Scanner sc = new Scanner(System.in);
        File currentDirectory = new File(System.getProperty("user.dir"));

        while (true) {
            reapAndPrintDoneOnly();
            System.out.print("$ ");

            if (!sc.hasNextLine()) {
                break;
            }

            String input = sc.nextLine();
            String originalCommand = input.trim();
            List<String> parts = parseInput(input);

            if (parts.isEmpty()) {
                continue;
            }

            boolean background = false;
            if (parts.get(parts.size() - 1).equals("&")) {
                background = true;
                parts.remove(parts.size() - 1);
                if (parts.isEmpty()) {
                    continue;
                }
            }

            RedirectInfo redirectInfo = getRedirectInfo(parts);
            if (parts.isEmpty()) {
                continue;
            }

            String command = parts.get(0);
            int pipeIndex = parts.indexOf("|");

            if (pipeIndex != -1) {
                List<List<String>> pipeline = new ArrayList<>();
                List<String> currentStage = new ArrayList<>();
                for (String part : parts) {
                    if (part.equals("|")) {
                        if (currentStage.isEmpty()) {
                            currentStage = null;
                            break;
                        }
                        pipeline.add(currentStage);
                        currentStage = new ArrayList<>();
                    } else {
                        currentStage.add(part);
                    }
                }
                if (currentStage == null || currentStage.isEmpty()) {
                    continue;
                }
                pipeline.add(currentStage);

                File pipelineDirectory = currentDirectory;
                for (List<String> stage : pipeline) {
                    if (stage.isEmpty()) {
                        continue;
                    }
                    String cmd = stage.get(0);
                    if (!isBuiltin(cmd) && findExecutable(cmd, pipelineDirectory) == null) {
                        System.out.println(cmd + ": command not found");
                        pipeline = null;
                        break;
                    }
                }
                if (pipeline == null) {
                    continue;
                }

                List<Process> processes = new ArrayList<>();
                List<Thread> builtinThreads = new ArrayList<>();
                java.io.InputStream lastInput = null;
                java.io.PipedOutputStream lastPipeOut = null;

                for (int stageIndex = 0; stageIndex < pipeline.size(); stageIndex++) {
                    List<String> stage = pipeline.get(stageIndex);
                    boolean stageBuiltin = isBuiltin(stage.get(0));
                    boolean isLastStage = stageIndex == pipeline.size() - 1;
                    java.io.PipedOutputStream nextPipeOut = null;
                    java.io.PipedInputStream nextPipeIn = null;

                    java.io.OutputStream stageOutput = null;
                    if (!isLastStage) {
                        nextPipeOut = new java.io.PipedOutputStream();
                        nextPipeIn = new java.io.PipedInputStream(nextPipeOut);
                        stageOutput = nextPipeOut;
                    }

                    if (stageBuiltin) {
                        final java.io.InputStream stageInput = lastInput == null ? System.in : lastInput;
                        final java.io.OutputStream stageOutputFinal = stageOutput;
                        Thread thread = new Thread(() -> {
                            try {
                                executeBuiltin(stage, stageInput,
                                        stageOutputFinal == null ? System.out : stageOutputFinal, System.err,
                                        pipelineDirectory);
                            } catch (IOException ignored) {
                            } finally {
                                if (stageOutputFinal != null) {
                                    closeQuietly(stageOutputFinal);
                                }
                            }
                        });
                        thread.setDaemon(true);
                        thread.start();
                        builtinThreads.add(thread);
                    } else {
                        Process process = startExternalProcess(stage, pipelineDirectory, lastInput, stageOutput);
                        processes.add(process);
                    }

                    closeQuietly(lastPipeOut);
                    lastPipeOut = nextPipeOut;
                    lastInput = nextPipeIn;
                }

                if (background) {
                    if (!processes.isEmpty()) {
                        Process lastProcess = processes.get(processes.size() - 1);
                        int jobNumber = nextJobNumber();
                        jobs.add(new Job(jobNumber, lastProcess, originalCommand));
                        System.out.println("[" + jobNumber + "] " + lastProcess.pid());
                        continue;
                    }
                    continue;
                }

                for (Thread thread : builtinThreads) {
                    thread.join();
                }
                for (Process process : processes) {
                    process.waitFor();
                }
                closeQuietly(lastPipeOut);
                closeQuietly(lastInput);
                continue;
            }

            if (command.equals("exit")) {
                int exitCode = 0;
                if (parts.size() > 1) {
                    try {
                        exitCode = Integer.parseInt(parts.get(1));
                    } catch (NumberFormatException ignored) {
                    }
                }
                System.exit(exitCode);
            } else if (command.equals("echo")) {
                PrintStream output = System.out;
                if (redirectInfo.stdoutRedirect) {
                    output = new PrintStream(new FileOutputStream(redirectInfo.stdoutFile, redirectInfo.stdoutAppend));
                }
                if (parts.size() > 1) {
                    output.println(String.join(" ", parts.subList(1, parts.size())));
                } else {
                    output.println();
                }
                if (redirectInfo.stdoutRedirect) {
                    output.close();
                }
                if (redirectInfo.stderrRedirect) {
                    new PrintStream(new FileOutputStream(redirectInfo.stderrFile, redirectInfo.stderrAppend)).close();
                }
            } else if (command.equals("pwd")) {
                System.out.println(currentDirectory.getCanonicalPath());
            } else if (command.equals("cd")) {
                if (parts.size() < 2) {
                    continue;
                }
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
                if (parts.size() < 2) {
                    continue;
                }
                String cmd = parts.get(1);
                if (isBuiltin(cmd)) {
                    System.out.println(cmd + " is a shell builtin");
                } else {
                    String executable = findExecutable(cmd);
                    if (executable != null) {
                        System.out.println(cmd + " is " + executable);
                    } else {
                        System.out.println(cmd + ": not found");
                    }
                }
            } else if (command.equals("jobs")) {
                int lastJobIndex = -1;
                int previousJobIndex = -1;
                for (int i = 0; i < jobs.size(); i++) {
                    previousJobIndex = lastJobIndex;
                    lastJobIndex = i;
                }
                for (int i = 0; i < jobs.size(); i++) {
                    Job job = jobs.get(i);
                    boolean alive = job.process.isAlive();
                    String marker = " ";
                    if (i == lastJobIndex) {
                        marker = "+";
                    } else if (i == previousJobIndex) {
                        marker = "-";
                    }
                    String status = String.format("%-24s", alive ? "Running" : "Done");
                    String commandText = job.command;
                    if (!alive && commandText.endsWith("&")) {
                        commandText = commandText.substring(0, commandText.length() - 1).trim();
                    }
                    System.out.println("[" + job.id + "]" + marker + "  " + status + commandText);
                }
                jobs.removeIf(job -> !job.process.isAlive());
            } else {
                String executable = findExecutable(command, currentDirectory);
                if (executable == null) {
                    System.out.println(command + ": command not found");
                    continue;
                }

                ProcessBuilder pb = new ProcessBuilder(parts);
                pb.directory(currentDirectory);
                pb.environment().put("PATH", System.getenv("PATH"));

                if (redirectInfo.stdoutRedirect) {
                    if (redirectInfo.stdoutAppend) {
                        pb.redirectOutput(ProcessBuilder.Redirect.appendTo(new File(redirectInfo.stdoutFile)));
                    } else {
                        pb.redirectOutput(new File(redirectInfo.stdoutFile));
                    }
                } else {
                    pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                }

                if (redirectInfo.stderrRedirect) {
                    if (redirectInfo.stderrAppend) {
                        pb.redirectError(ProcessBuilder.Redirect.appendTo(new File(redirectInfo.stderrFile)));
                    } else {
                        pb.redirectError(new File(redirectInfo.stderrFile));
                    }
                } else {
                    pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                }

                Process process = pb.start();

                if (background) {
                    int jobNumber = nextJobNumber();
                    jobs.add(new Job(jobNumber, process, originalCommand));
                    System.out.println("[" + jobNumber + "] " + process.pid());
                    continue;
                }

                process.waitFor();
            }
        }
    }
}
