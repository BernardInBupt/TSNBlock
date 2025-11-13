package TSNBlock.math;

import java.io.PrintWriter;

import static TSNBlock.settings.SimulationConfiguration.INF;

public class FloydWarshallWithPath {

    public static void floydWarshallWithPath(int[][] dist, int V, int[][] next, PrintWriter File) {
        // 1. 初始输出... (保持不变)
        File.println("Distances between every pair of vertices:");
        for (int i = 0; i < V; i++) {
            for (int j = 0; j < V; j++) {
                if (dist[i][j] == INF)
                    File.print("INF" + "\t\t");
                else
                    File.print(dist[i][j] + "\t\t");
            }
            File.println();
        }

        // 2. 核心算法 (保持不变)
        for (int k = 0; k < V; k++) {
            for (int i = 0; i < V; i++) {
                for (int j = 0; j < V; j++) {
                    if (dist[i][k] != INF && dist[k][j] != INF && dist[i][k] + dist[k][j] < dist[i][j]) {
                        dist[i][j] = dist[i][k] + dist[k][j];
                        next[i][j] = next[i][k];
                    }
                }
            }
        }

        // 3. 负权环检测 (新增)
        if (checkNegativeCycle(dist, V, File)) {
            // 如果检测到负权环，可以根据需要选择是否继续打印 Solution
            throw new IllegalArgumentException("存在负环"); // 通常直接终止，因为结果无效
        }

        // 4. 输出结果 (仅在无负权环时执行)
        printSolution(dist, V, next, File);
    }
    // 在 FloydWarshallWithPath 类中添加此方法
    public static boolean checkNegativeCycle(int[][] dist, int V, PrintWriter File) {
        boolean hasNegativeCycle = false;
        for (int i = 0; i < V; i++) {
            // 检查主对角线是否小于 0
            if (dist[i][i] < 0) {
                File.println("\n*** WARNING: Negative cycle detected! ***");
                File.println("The graph contains a negative cycle passing through vertex " + i + ".");
                File.println("The computed shortest path results are invalid.");
                hasNegativeCycle = true;
                break;
            }
        }
        if (hasNegativeCycle) {
            File.flush();
        }
        return hasNegativeCycle;
    }

    public static void printSolution(int[][] dist, int V, int[][] next, PrintWriter File) {
        File.println("Shortest distances between every pair of vertices:");
        for (int i = 0; i < V; i++) {
            for (int j = 0; j < V; j++) {
                if (dist[i][j] == INF){
                    File.print("INF" + "\t\t");
                }
                else{
                    if(dist[i][j]>=1000) {
                        File.print(dist[i][j] + "\t");
                    }else {
                        File.print(dist[i][j] + "\t\t");
                    }
                }
            }
            File.println();
        }

        File.println("Next vertices:");
        for (int i = 0; i < V; i++) {
            for (int j = 0; j < V; j++) {
                File.print(next[i][j] + "\t\t");
            }
            File.println();
        }

        File.println("\nPaths:");
        for (int i = 0; i < V; i++) {
            for (int j = 0; j < V; j++) {
                if (i != j && next[i][j] != -1) {
                    File.print("Shortest path from " + i + " to " + j + " is (" + i);
                    printPath(i, j, next, File);
                    File.println(")");
                }
            }
        }
        File.flush();

    }

    static void printPath(int u, int v,int[][] next , PrintWriter File) {
        if (next[u][v] == -1) {
            return;
        }
        while (u != v) {
            u = next[u][v];
            File.print(" " + u);
        }
    }

    static int getNextDestination(int u, int v, int[][] next) {
        if(u != v){
            return next[u][v];
        }else{
            return -1;
        }
    }

    // public static void main(String[] args) {
    //     FloydWarshallWithPath fw = new FloydWarshallWithPath();
    //     int[][] graph = {
    //             {0, 3, INF, 5},
    //             {2, 0, INF, 4},
    //             {INF, 1, 0, INF},
    //             {INF, INF, 2, 0}
    //     };
    //     // fw.floydWarshallWithPath(graph, 4);
    // }
}
