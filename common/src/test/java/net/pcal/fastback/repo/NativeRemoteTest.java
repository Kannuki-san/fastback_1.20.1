package net.pcal.fastback.repo;

import net.pcal.fastback.logging.Log4jLogger;
import net.pcal.fastback.logging.SystemLogger;
import net.pcal.fastback.utils.ProcessException;
import org.apache.logging.log4j.LogManager;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class NativeRemoteTest {
    @TempDir Path dir;

    @BeforeAll
    static void setup() {
        SystemLogger.Singleton.register(new Log4jLogger(LogManager.getLogger("native-remote-test")));
    }

    @Test
    void parseHeads() throws Exception {
        String ref = "refs/heads/abcd/2026-12-14_12-00-00";
        assertEquals(List.of(ref), PushUtils.parseRemoteHeads(List.of("a".repeat(40) + "\t" + ref)));
        assertTrue(PushUtils.parseRemoteHeads(List.of()).isEmpty());
        assertThrows(IOException.class, () -> PushUtils.parseRemoteHeads(List.of("unexpected output")));
    }

    @Test
    void listRemoteHeadsAndDistinguishFailure() throws Exception {
        Path remote = dir.resolve("remote.git");
        Path worktree = dir.resolve("worktree");
        git("init", "--bare", remote.toString());
        git("init", worktree.toString());
        git("-C", worktree.toString(), "remote", "add", "origin", remote.toString());

        assertTrue(PushUtils.native_lsRemote(worktree, "origin").isEmpty());
        git("-C", worktree.toString(), "-c", "user.name=Test", "-c", "user.email=test@example.invalid",
                "commit", "--allow-empty", "-m", "snapshot");
        String branch = "abcd/2026-12-14_12-00-00";
        git("-C", worktree.toString(), "push", "origin", "HEAD:refs/heads/" + branch);
        git("-C", worktree.toString(), "tag", "not-a-snapshot");
        git("-C", worktree.toString(), "push", "origin", "--tags");
        assertEquals(List.of("refs/heads/" + branch), PushUtils.native_lsRemote(worktree, "origin"));

        git("-C", worktree.toString(), "push", "origin", "--delete", branch);
        assertTrue(PushUtils.native_lsRemote(worktree, "origin").isEmpty());
        git("-C", worktree.toString(), "remote", "set-url", "origin", dir.resolve("missing.git").toString());
        assertThrows(ProcessException.class, () -> PushUtils.native_lsRemote(worktree, "origin"));
    }

    private void git(String... args) throws Exception {
        String[] command = new String[args.length + 1];
        command[0] = "git";
        System.arraycopy(args, 0, command, 1, args.length);
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(0, process.waitFor(), output);
    }
}
