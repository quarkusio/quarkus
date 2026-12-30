package io.quarkus.dev.console;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.PrintStream;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

public abstract class QuarkusConsole {

    public static final int TEST_STATUS = 100;
    public static final int TEST_RESULTS = 200;
    public static final int COMPILE_ERROR = 300;

    /**
     * @deprecated this should never have been public in the first place.
     */
    @Deprecated(forRemoval = true, since = "3.32")
    public static final String FORCE_COLOR_SUPPORT = "io.quarkus.force-color-support";

    /**
     * @deprecated this should never have been public in the first place.
     */
    @Deprecated(forRemoval = true, since = "3.32")
    public static final boolean IS_CON_EMU_ANSI = TerminalUtils.IS_CON_EMU_ANSI;

    /**
     * @deprecated this should never have been public in the first place.
     */
    @Deprecated(forRemoval = true, since = "3.32")
    public static final boolean IS_CYGWIN = TerminalUtils.IS_CYGWIN;

    /**
     * @deprecated this should never have been public in the first place.
     */
    @Deprecated(forRemoval = true, since = "3.32")
    public static final boolean IS_MINGW_XTERM = TerminalUtils.IS_MINGW_XTERM;

    protected volatile Consumer<int[]> inputHandler;

    public static volatile QuarkusConsole INSTANCE = new BasicConsole(hasColorSupport(), false, System.out::print);

    public static volatile boolean installed;

    protected static final List<BiPredicate<String, Boolean>> outputFilters = new CopyOnWriteArrayList<>();

    private volatile boolean started = false;

    static boolean redirectsInstalled = false;

    public final static PrintStream ORIGINAL_OUT = System.out;
    public final static PrintStream ORIGINAL_ERR = System.err;
    public final static InputStream ORIGINAL_IN = System.in;

    public static PrintStream REDIRECT_OUT = null;
    public static PrintStream REDIRECT_ERR = null;
    public static StateChangeInputStream REDIRECT_IN;
    protected volatile boolean userReadInProgress;

    public synchronized static void installRedirects() {
        if (redirectsInstalled) {
            return;
        }
        redirectsInstalled = true;

        //force console init
        //otherwise you can get a stack overflow as it sees the redirected output
        QuarkusConsole.INSTANCE.isInputSupported();
        REDIRECT_OUT = new RedirectPrintStream(false);
        REDIRECT_ERR = new RedirectPrintStream(true);
        REDIRECT_IN = new StateChangeInputStream();
        System.setOut(REDIRECT_OUT);
        System.setErr(REDIRECT_ERR);
        System.setIn(REDIRECT_IN);
    }

    public synchronized static void uninstallRedirects() {
        if (!redirectsInstalled) {
            return;
        }

        if (REDIRECT_OUT != null) {
            REDIRECT_OUT.flush();
            REDIRECT_OUT.close();
            REDIRECT_OUT = null;
        }
        if (REDIRECT_ERR != null) {
            REDIRECT_ERR.flush();
            REDIRECT_ERR.close();
            REDIRECT_ERR = null;
        }
        REDIRECT_IN = null;
        System.setOut(ORIGINAL_OUT);
        System.setErr(ORIGINAL_ERR);
        System.setIn(ORIGINAL_IN);

        redirectsInstalled = false;
    }

    /**
     * @deprecated
     */
    @Deprecated(forRemoval = true, since = "3.32")
    public static boolean hasColorSupport() {
        return TerminalUtils.hasColorSupport();
    }

    public static void start() {
        INSTANCE.startInternal();
    }

    private synchronized void startInternal() {
        if (started) {
            return;
        }
        started = true;
    }

    public void setInputHandler(Consumer<int[]> inputHandler) {
        this.inputHandler = inputHandler;
    }

    public abstract void doReadLine();

    /**
     * Called when the line being read after {@link #doReadLine()} changes, so that consoles whose terminal does not echo
     * the input can display it.
     */
    public void readLineUpdated(String line) {

    }

    public abstract StatusLine registerStatusLine(int priority);

    public abstract void setPromptMessage(String message);

    public abstract void write(boolean errorStream, String s);

    public abstract void write(boolean errorStream, byte[] buf, int off, int len);

    public void exitCliMode() {
        //noop for the non-aesh console
    }

    /**
     * Exposes single character aliases so they can be displayed in the help screen
     */
    public Map<Character, String> singleLetterAliases() {
        return Map.of();
    }

    /**
     * runs a single letter alias
     */
    public void runAlias(char alias) {

    }

    protected String stripAnsiCodes(String s) {
        if (s == null) {
            return null;
        }
        s = s.replaceAll("\\u001B\\[(.*?)[a-zA-Z]", "");
        return s;
    }

    public static void addOutputFilter(BiPredicate<String, Boolean> logHandler) {
        outputFilters.add(logHandler);
    }

    public static void removeOutputFilter(BiPredicate<String, Boolean> logHandler) {
        outputFilters.remove(logHandler);
    }

    protected boolean shouldWrite(boolean errorStream, String s) {
        boolean ok = true;
        for (var i : outputFilters) {
            if (!i.test(s, errorStream)) {
                //no early exit as filters can also record output
                ok = false;
            }
        }
        return ok;
    }

    public boolean isInputSupported() {
        return true;
    }

    public boolean isAnsiSupported() {
        return false;
    }

    protected void userReadStart() {

    }

    protected void userReadStop() {

    }

    public static class StateChangeInputStream extends InputStream {

        private final LinkedBlockingDeque<Integer> queue = new LinkedBlockingDeque<>();

        private volatile boolean reading;

        public synchronized boolean acceptInput(int input) {
            if (reading) {
                queue.add(input);
                notifyAll();
                return true;
            }
            return false;
        }

        @Override
        public synchronized int read() throws IOException {
            reading = true;
            try {
                while (queue.isEmpty()) {
                    try {
                        wait();
                    } catch (InterruptedException e) {
                        throw new InterruptedIOException();
                    }
                }
                return queue.pollFirst();
            } finally {
                reading = false;
            }
        }

        @Override
        public synchronized int read(byte[] b, int off, int len) throws IOException {
            reading = true;
            int read = 0;
            try {
                while (read < len) {
                    while (queue.isEmpty()) {
                        try {
                            wait();
                        } catch (InterruptedException e) {
                            throw new InterruptedIOException();
                        }
                    }
                    byte byteValue = queue.poll().byteValue();
                    b[read++] = byteValue;
                    if (byteValue == '\n' || byteValue == '\r') {
                        return read;
                    }
                }
                return read;
            } finally {
                reading = false;
            }
        }
    }
}
