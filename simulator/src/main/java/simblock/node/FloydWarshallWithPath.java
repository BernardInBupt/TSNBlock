package simblock.node;

import java.io.PrintWriter;
import java.util.Arrays;
import java.util.Stack;
import static simblock.settings.SimulationConfiguration.INF;

public class FloydWarshallWithPath {

    public static void floydWarshallWithPath(int[][] dist, int V, int[][] next, PrintWriter File) {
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
        // 输出结果
        printSolution(dist, V, next, File);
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
