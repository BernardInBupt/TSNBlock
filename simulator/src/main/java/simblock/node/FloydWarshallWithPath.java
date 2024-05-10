package simblock.node;

import java.io.PrintWriter;
import java.util.Arrays;
import java.util.Stack;

public class FloydWarshallWithPath {
    public final static int INF = 99999;
    static int[][] next;

    void floydWarshallWithPath(int graph[][], int V, PrintWriter File) {
        int[][] dist = new int[V][V];
        next = new int[V][V];

        // 初始化距离矩阵和路径矩阵
        for (int i = 0; i < V; i++) {
            for (int j = 0; j < V; j++) {
                dist[i][j] = graph[i][j];
                if (graph[i][j] != INF && i != j) {
                    next[i][j] = j;
                } else {
                    next[i][j] = -1;
                }
            }
        }

        // 核心算法
        for (int k = 0; k < V; k++) {
            for (int i = 0; i < V; i++) {
                for (int j = 0; j < V; j++) {
                    if (dist[i][k] + dist[k][j] < dist[i][j]) {
                        dist[i][j] = dist[i][k] + dist[k][j];
                        next[i][j] = next[i][k];
                    }
                }
            }
        }

        // // 输出结果
        // printSolution(dist, V, int[][] next, File);
    }

    public static void printSolution(int dist[][], int V, int[][] next, PrintWriter File) {
        File.println("Shortest distances between every pair of vertices:");
        for (int i = 0; i < V; i++) {
            for (int j = 0; j < V; j++) {
                if (dist[i][j] == INF)
                    File.print("INF ");
                else
                    File.print(dist[i][j] + "   ");
            }
            File.println();
        }

        File.println("\nPaths:");
        for (int i = 0; i < V; i++) {
            for (int j = 0; j < V; j++) {
                if (i != j && next[i][j] != -1) {
                    File.print("Shortest path from " + i + " to " + j + " is (" + i);
                    printPath(i, j, next, File);
                    File.println(" " + j + ")");
                }
            }
        }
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

    public static void main(String[] args) {
        FloydWarshallWithPath fw = new FloydWarshallWithPath();
        int graph[][] = {
                {0, 3, INF, 5},
                {2, 0, INF, 4},
                {INF, 1, 0, INF},
                {INF, INF, 2, 0}
        };
        // fw.floydWarshallWithPath(graph, 4);
    }
}
