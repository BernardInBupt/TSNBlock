// package TSNBlock.math.HeuristicAlgorithms;
//
// import java.util.*;
// // 本代码用于学习类对象之间比较的关系
// public class CompareSets {
//     public static class RelayingMessage{ //RelayingMessage
//         public int from;
//         public int to;
//         public int phase;
//         public RelayingMessage(int from, int to, int phase) {
//             this.from = from;
//             this.to = to;
//             this.phase = phase;
//         }
//
//         @Override
//         public boolean equals(Object o) {
//             // 如果是同一个对象，直接返回 true
//             if (this == o) return true;
//             // 如果是不同类型的对象，返回 false
//             if (o == null || getClass() != o.getClass()) return false;
//             RelayingMessage that = (RelayingMessage) o;
//             // 比较字段
//             return from == that.from && to == that.to && phase == that.phase;
//         }
//
//         @Override
//         public int hashCode() {
//             // 使用字段的哈希码组合生成哈希值
//             return Objects.hash(from, to, phase);
//         }
//         public String toString() {
//             return "{" +
//                     this.from +
//                     "to" + this.to+
//                     ":" + this.phase +
//                     '}';
//         }
//     }
//     public static void main(String[] args) {
//         // 定义两个集合
//         Set<RelayingMessage> set1 = new HashSet<>();
//         set1.add(new RelayingMessage(1, 2, 0));
//         set1.add(new RelayingMessage(1, 3, 0));
//         set1.add(new RelayingMessage(1, 1, 0));
//         Set<RelayingMessage> set2 = new HashSet<>();
//         set2.add(new RelayingMessage(1, 1, 0));
//         set2.add(new RelayingMessage(1, 2, 0));
//         set2.add(new RelayingMessage(1, 3, 0));
//         // 比较两个集合
//         if (set1.equals(set2)) {
//             System.out.println("true");
//         } else {
//             System.out.println("false");
//         }
//         // 定义两个集合
//         Queue<RelayingMessage> queue1 = new LinkedList<RelayingMessage>();
//         queue1.add(new RelayingMessage(1, 2, 0));
//         queue1.add(new RelayingMessage(1, 1, 0));
//         queue1.add(new RelayingMessage(1, 3, 0));
//         Queue<RelayingMessage> queue2 = new LinkedList<RelayingMessage>();
//         queue2.add(new RelayingMessage(1, 1, 0));
//         queue2.add(new RelayingMessage(1, 2, 0));
//         queue2.add(new RelayingMessage(1, 3, 0));
//         // 比较两个集合
//         if (queue1.equals(queue2)) {
//             System.out.println("true");
//         } else {
//             System.out.println("false");
//         }
//         // 比较两个集合
//         if ((queue1.hashCode()) == (queue2.hashCode())) {
//             System.out.println("true");
//         } else {
//             System.out.println("false");
//         }
//     }
// }
//
