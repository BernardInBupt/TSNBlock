package TSNBlock.math;

import java.util.*;

public class ConnectedGraphGenerator {

    public static void main(String[] args) {
        int N = 10; // 节点数
        int M = 15; // 边数，必须 >= (N - 1) 保证连通性

        if (M < N - 1) {
            System.out.println("无法生成连通图，边数至少需要 N-1 条！");
            return;
        }

        List<int[]> edges = generateConnectedGraph(N, M);
        System.out.println("生成的连通图的边：");
        for (int[] edge : edges) {
            System.out.println(Arrays.toString(edge));
        }
    }

    public static List<int[]> generateConnectedGraph(int N, int M) {
        Random random = new Random();
        List<int[]> edges = new ArrayList<>();
        Set<String> existingEdges = new HashSet<>();

        // 1. 生成最小生成树，确保连通性
        List<Integer> connected = new ArrayList<>();
        List<Integer> remaining = new ArrayList<>();
        for (int i = 0; i < N; i++) {
            remaining.add(i);
        }

        // 随机选择第一个节点
        connected.add(remaining.remove(random.nextInt(remaining.size())));

        while (!remaining.isEmpty()) {
            int from = connected.get(random.nextInt(connected.size()));
            int to = remaining.remove(random.nextInt(remaining.size()));

            // 添加边到结果中
            edges.add(new int[]{from, to});
            existingEdges.add(edgeKey(from, to));
            connected.add(to);
        }

        // 2. 添加随机边，直到达到 M 条
        while (edges.size() < M) {
            int from = random.nextInt(N);
            int to = random.nextInt(N);

            // 确保无自环且无重复边
            if (from != to && !existingEdges.contains(edgeKey(from, to))) {
                edges.add(new int[]{from, to});
                existingEdges.add(edgeKey(from, to));
            }
        }

        return edges;
    }

    // 辅助方法：生成边的唯一标识（无向边）
    private static String edgeKey(int a, int b) {
        return a < b ? a + "-" + b : b + "-" + a;
    }
}
