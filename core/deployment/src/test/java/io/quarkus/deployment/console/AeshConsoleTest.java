package io.quarkus.deployment.console;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.aesh.terminal.Attributes;
import org.aesh.terminal.BaseDevice;
import org.aesh.terminal.Connection;
import org.aesh.terminal.Device;
import org.aesh.terminal.tty.Size;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.quarkus.dev.console.QuarkusConsole;

public class AeshConsoleTest {

    private final List<String> readLines = new ArrayList<>();
    private QuarkusConsole originalConsole;
    private QuarkusConsole.StateChangeInputStream originalRedirectIn;

    @BeforeEach
    public void setUp() {
        originalConsole = QuarkusConsole.INSTANCE;
        originalRedirectIn = QuarkusConsole.REDIRECT_IN;
        QuarkusConsole.REDIRECT_IN = new QuarkusConsole.StateChangeInputStream();
    }

    @AfterEach
    public void tearDown() {
        QuarkusConsole.INSTANCE = originalConsole;
        QuarkusConsole.REDIRECT_IN = originalRedirectIn;
        AeshConsole.statusMap.clear();
    }

    @Test
    public void testReadLineIsDisplayedOnNativeWindowsTerminal() {
        FakeConnection connection = startReadLine("windows");

        connection.type("fox");
        assertThat(connection.lastWrite()).endsWith("\nfox");

        connection.type("\b");
        assertThat(connection.lastWrite()).endsWith("\nfo");

        connection.type("o");
        connection.type("\u001b[D");
        assertThat(connection.lastWrite()).endsWith("\nfoo^[[D");

        connection.type("\b\b\b\r");
        assertThat(connection.lastWrite()).endsWith("--\n");
        assertThat(readLines).containsExactly("foo");
    }

    @Test
    public void testBackspaceOnEmptyReadLine() {
        FakeConnection connection = startReadLine("windows");

        connection.type("\b\u007fa\r");

        assertThat(readLines).containsExactly("a");
    }

    @Test
    public void testReadLineIsNotDisplayedWhenTerminalEchoes() {
        FakeConnection connection = startReadLine("xterm-256color");
        int writes = connection.writes.size();

        connection.type("foo\n");

        assertThat(connection.writes).hasSize(writes);
        assertThat(readLines).containsExactly("foo");
    }

    private FakeConnection startReadLine(String deviceType) {
        FakeConnection connection = new FakeConnection(deviceType);
        AeshConsole console = new AeshConsole(connection);
        ConsoleStateManager manager = new ConsoleStateManager();
        manager.createContext("Test")
                .addCommandInternal(new ConsoleCommand('e', "Edit", "to edit", 100, null, readLines::add));
        console.setInputHandler(manager.consumer);
        connection.type("e");
        return connection;
    }

    private static class FakeConnection extends DelegateConnection {

        private final Device device;
        private final List<String> writes = new ArrayList<>();

        FakeConnection(String deviceType) {
            super(null);
            this.device = new BaseDevice(deviceType);
        }

        void type(String keys) {
            stdinHandler().accept(keys.codePoints().toArray());
        }

        String lastWrite() {
            return writes.get(writes.size() - 1);
        }

        @Override
        public Device device() {
            return device;
        }

        @Override
        public Size size() {
            return new Size(80, 24);
        }

        @Override
        public Connection write(String s) {
            writes.add(s);
            return this;
        }

        @Override
        public Attributes enterRawMode() {
            return new Attributes();
        }

        @Override
        public void setAttributes(Attributes attributes) {
        }

        @Override
        public void close() {
        }
    }
}
