private static List<String> parseInput(String input) {

    List<String> tokens = new ArrayList<>();

    StringBuilder current = new StringBuilder();

    boolean inSingleQuote = false;
    boolean inDoubleQuote = false;

    for (int i = 0; i < input.length(); i++) {

        char c = input.charAt(i);

        if (c == '\'' && !inDoubleQuote) {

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