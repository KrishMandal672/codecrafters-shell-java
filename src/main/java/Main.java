import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Scanner;

public class Main {

    public static void main(String[] args) throws IOException, InterruptedException {

        Scanner sc = new Scanner(System.in);

        while (true) {

            System.out.print("$ ");

            String input = sc.nextLine();

            String[] parts = input.split(" ");

            String command = parts[0];

            if (command.equals("exit")) {
                break;
            }

            if (command.equals("echo")) {

                if (parts.length > 1) {
                    System.out.println(String.join(" ", Arrays.copyOfRange(parts, 1, parts.length)));
                } else {
                    System.out.println();
                }

            } else if (command.equals("pwd")) {

                System.out.println(System.getProperty("user.dir"));

            } else if (command.equals("type")) {

                String cmd = parts[1];

                if (cmd.equals("echo") || cmd.equals("exit") || cmd.equals("type") || cmd.equals("pwd")) {

                    System.out.println(cmd + " is a shell builtin");

                } else {

                    String path = System.getenv("PATH");
                    String[] directories = path.split(File.pathSeparator);

                    boolean found = false;

                    for (String dir : directories) {

                        File file = new File(dir, cmd);

                        if (file.exists() && file.isFile() && file.canExecute()) {

                            System.out.println(cmd + " is " + file.getAbsolutePath());

                            found = true;

                            break;
                        }
                    }

                    if (!found) {
                        System.out.println(cmd + ": not found");
                    }
                }

            } else {

                String path = System.getenv("PATH");
                String[] directories = path.split(File.pathSeparator);

                boolean found = false;

                for (String dir : directories) {

                    File file = new File(dir, command);

                    if (file.exists() && file.isFile() && file.canExecute()) {

                        ProcessBuilder pb = new ProcessBuilder(parts);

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