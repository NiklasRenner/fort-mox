package dk.renner.vault.shared;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ActivityTest {
    @Test
    void listsRunningTasksOldestFirstAndForgetsFinishedOnes() {
        Activity activity = new Activity();
        try (var a = activity.start("Importing a.csv")) {
            try (var b = activity.start("Updating current prices")) {
                assertThat(activity.running()).containsExactly("Importing a.csv", "Updating current prices");
            }
            assertThat(activity.running()).containsExactly("Importing a.csv");
        }
        assertThat(activity.running()).isEmpty();
    }
}
