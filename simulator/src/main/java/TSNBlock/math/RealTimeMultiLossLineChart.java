// package TSNBlock.math;
//
// import org.jfree.chart.ChartFactory;
// import org.jfree.chart.ChartPanel;
// import org.jfree.chart.JFreeChart;
// import org.jfree.chart.plot.PlotOrientation;
// import org.jfree.chart.plot.XYPlot;
// import org.jfree.chart.renderer.xy.XYLineAndShapeRenderer;
// import org.jfree.data.xy.XYSeries;
// import org.jfree.data.xy.XYSeriesCollection;
//
// import javax.swing.*;
// import java.awt.*;
//
// import static TSNBlock.settings.SimulationConfiguration.SET_MAXITERATION;
//
// public class RealTimeMultiLossLineChart extends JFrame {
//
//     private static XYSeries series1; // 第一条线的数据
//     private static XYSeries series2; // 第二条线的数据
//     private static XYSeries series3; // 第二条线的数据
//     private static XYSeries series4; // 第二条线的数据
//     private static XYSeries series5; // 第二条线的数据
//
//     private static int iteration = 0; // 迭代计数
//     private static final int MAXITERATION = SET_MAXITERATION; // 迭代上限
//
//     public RealTimeMultiLossLineChart() {
//         super("Real-Time Line Chart Example");
//
//         // 创建数据集
//         series1 = new XYSeries("W Cross Loss");
//         series2 = new XYSeries("CD Loss");
//         series3 = new XYSeries("CD Cross Loss");
//         series4 = new XYSeries("CD* Means");
//         series5 = new XYSeries("CD* Max");
//
//         XYSeriesCollection dataset = new XYSeriesCollection();
//         dataset.addSeries(series1);
//         dataset.addSeries(series2);
//         dataset.addSeries(series3);
//         dataset.addSeries(series4);
//         dataset.addSeries(series5);
//
//
//
//         // 创建折线图
//         JFreeChart chart = ChartFactory.createXYLineChart(
//                 "Real-Time MultiLoss Function",  // 图表标题
//                 "Iterations",               // X 轴标签
//                 "Loss",                     // Y 轴标签
//                 dataset,                    // 数据集
//                 PlotOrientation.VERTICAL,
//                 true,                       // 显示图例
//                 true,
//                 false
//         );
//
//         // 获取绘图对象，设置自动调整 Y 轴
//         XYPlot plot = chart.getXYPlot();
//         plot.getRangeAxis().setAutoRange(true); // 自动调整 Y 轴
//         plot.getDomainAxis().setRange(0.0, MAXITERATION); // 固定 X 轴范围
//
//         // 设置折线的样式
//         XYLineAndShapeRenderer renderer = new XYLineAndShapeRenderer();
//         renderer.setSeriesShapesVisible(0, false); // 第一条线不显示数据点形状
//         renderer.setSeriesShapesVisible(1, false); // 第二条线不显示数据点形状
//         plot.setRenderer(renderer);
//
//         // 添加图表到窗口
//         ChartPanel chartPanel = new ChartPanel(chart);
//         chartPanel.setPreferredSize(new Dimension(800, 600));
//         setContentPane(chartPanel);
//     }
//
//     // 更新图表中的数据点
//     public static void updateChart(double loss1, double loss2, double loss3, double loss4, int loss5) {
//         // 添加新的数据点
//         series1.add(iteration, loss1);
//         series2.add(iteration, loss2);
//         series3.add(iteration, loss3);
//         series4.add(iteration, loss4);
//         series5.add(iteration, loss5);
//
//
//         // 每次迭代增加
//         iteration++;
//     }
// }
