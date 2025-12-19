package TSNBlock.math;

import org.jfree.chart.ChartFactory;
import org.jfree.chart.ChartPanel;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.plot.PlotOrientation;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.renderer.xy.XYLineAndShapeRenderer;
import org.jfree.data.xy.XYSeries;
import org.jfree.data.xy.XYSeriesCollection;
import TSNBlock.math.HeuristicAlgorithms.solution;

import javax.swing.*;
import java.awt.*;

import static TSNBlock.math.HeuristicAlgorithms.SimulatedAnnealing.simulatedAnnealing;
import static TSNBlock.settings.SimulationConfiguration.SET_MAXITERATION;
// import static TSNBlock.math.HeuristicAlgorithms.SimulatedAnnealing.simulatedAnnealing;

public class RealTimeLossLineChart extends JFrame {

    private static XYSeries series1; // 第一条线的数据
    private static XYSeries series2; // 第二条线的数据
    private static XYSeries series3; // 第二条线的数据
	private static XYSeries series4; // 第二条线的数据


    private static int iteration = 0; // 迭代计数
    private static final int MAXITERATION = SET_MAXITERATION; // 迭代上限

    public RealTimeLossLineChart() {
        super("Real-Time Line Chart Example");

        // 创建数据集
        series1 = new XYSeries("New Loss");
        series2 = new XYSeries("Best Loss");
        series3 = new XYSeries("Temperature");
		series4 = new XYSeries("Exp Loss");// 闭式解的loss值


        XYSeriesCollection dataset = new XYSeriesCollection();
        dataset.addSeries(series1);
        dataset.addSeries(series2);
		dataset.addSeries(series3);
        dataset.addSeries(series4);


        // 创建折线图
        JFreeChart chart = ChartFactory.createXYLineChart(
                "Real-Time Loss Function",  // 图表标题
                "Iterations",               // X 轴标签
                "Loss",                     // Y 轴标签
                dataset,                    // 数据集
                PlotOrientation.VERTICAL,
                true,                       // 显示图例
                true,
                false
        );

        // 获取绘图对象，设置自动调整 Y 轴
        XYPlot plot = chart.getXYPlot();
        plot.getRangeAxis().setAutoRange(true); // 自动调整 Y 轴
        plot.getDomainAxis().setRange(0.0, MAXITERATION); // 固定 X 轴范围

        // 设置折线的样式
        XYLineAndShapeRenderer renderer = new XYLineAndShapeRenderer();
        renderer.setSeriesShapesVisible(0, false); // 第一条线不显示数据点形状
		renderer.setSeriesShapesVisible(1, false); // 第二条线不显示数据点形状
		renderer.setSeriesShapesVisible(2, false); // 第3条线不显示数据点形状
		renderer.setSeriesShapesVisible(3, false); // 第4条线不显示数据点形状
        plot.setRenderer(renderer);

        // 添加图表到窗口
        ChartPanel chartPanel = new ChartPanel(chart);
        chartPanel.setPreferredSize(new Dimension(800, 600));
        setContentPane(chartPanel);
    }

    // 更新图表中的数据点
    public static void updateChart(double NewLoss, double BestLoss, double Temperature, double ExpLoss) {
        // 添加新的数据点
        series1.add(iteration, NewLoss);
        series2.add(iteration, BestLoss);
		series3.add(iteration, Temperature);
		series4.add(iteration, ExpLoss);

        // 每次迭代增加
        iteration++;
    }

    // // 模拟机器学习迭代
    // public void simulateTraining() {
    //     Random random = new Random();
    //
    //     // 模拟多轮机器学习迭代
    //     while (iteration <= MAXITERATION) {
    //         try {
    //             // 假设每轮机器学习迭代大约需要100ms
    //             Thread.sleep(100);
    //
    //             // 生成模拟的损失值
    //             double loss = 100 / (iteration + 1.0) + random.nextDouble();
    //
    //             // 更新图表
    //             updateChart(loss);
    //
    //         } catch (InterruptedException e) {
    //             e.printStackTrace();
    //         }
    //     }
    // }
    // 模拟机器学习迭代
    public solution Annealing() {
        double initialTemperature = 1000;    // 初始温度
        double coolingRate = 0.98;            // 降温速率
        int maxIterations = MAXITERATION;             // 最大迭代次数
        // TODO 迭代
        solution bestSolution = simulatedAnnealing(initialTemperature, coolingRate, maxIterations);
        return bestSolution;
    }

    // // 每次机器学习迭代后，折线图即时更新，固定横轴范围为最近 100 次迭代，纵轴自动调整，实时展示损失值变化，刷新平滑流畅。
    // public static void main(String[] args) {
    //     SwingUtilities.invokeLater(() -> {
    //         RealTimeLineChart example = new RealTimeLineChart("Real-Time Line Chart Example");
    //         example.setSize(800, 600);
    //         example.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
    //         example.setVisible(true);
    //
    //         // 开始模拟训练和实时图表更新
    //         new Thread(example::simulateTraining).start();
    //     });
    // }
}
