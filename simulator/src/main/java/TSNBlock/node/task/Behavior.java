package TSNBlock.node.task;

public interface Behavior{

    /**
     * Gets the execution duration of the task in milliseconds of simulated time.
     *
     * @return the execution duration of the task
     */
    // TODO this is not an interval this is a duration
    long getDuration();

    /**
     * Run the task.
     */
    void run();
}