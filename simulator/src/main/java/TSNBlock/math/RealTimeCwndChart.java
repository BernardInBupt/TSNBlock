package TSNBlock.math;

import TSNBlock.math.HeuristicAlgorithms.solution;
import org.jfree.chart.ChartFactory;
import org.jfree.chart.ChartPanel;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.plot.PlotOrientation;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.renderer.xy.XYLineAndShapeRenderer;
import org.jfree.data.xy.XYSeries;
import org.jfree.data.xy.XYSeriesCollection;

import javax.swing.*;
import java.awt.*;

import static TSNBlock.settings.SimulationConfiguration.BLOCK_STOP_HEIGHT;
import static TSNBlock.settings.SimulationConfiguration.SET_MAXITERATION;
// import static TSNBlock.math.HeuristicAlgorithms.SimulatedAnnealing.simulatedAnnealing;

public class RealTimeCwndChart extends JFrame {

    private static XYSeries series1; // 第一条线的数据
    private static XYSeries series2; // 第二条线的数据
    private static XYSeries series3; // 第一条线的数据
    private static XYSeries series4; // 第二条线的数据

    private static int iteration = 0; // 迭代计数
    // private static final int MAXITERATION = BLOCK_STOP_HEIGHT; // 迭代上限
    private static final int MAXITERATION = 100000; // 迭代上限


    public RealTimeCwndChart() {
        super("Real-Time Line Chart Example");

        // 创建数据集
        series1 = new XYSeries("CWND_TS");
        series2 = new XYSeries("CWND_HBW");
        series3 = new XYSeries("RWND_TS");
        series4 = new XYSeries("RWND_HBW");

        XYSeriesCollection dataset = new XYSeriesCollection();
        dataset.addSeries(series1);
        dataset.addSeries(series2);
        dataset.addSeries(series3);
        dataset.addSeries(series4);


        // 创建折线图
        JFreeChart chart = ChartFactory.createXYLineChart(
                "CWND Vary through Time",  // 图表标题
                "ACK_Consequence",               // X 轴标签
                "CWND(B)",                     // Y 轴标签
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
        renderer.setSeriesShapesVisible(2, false); // 第一条线不显示数据点形状
        renderer.setSeriesShapesVisible(3, false); // 第二条线不显示数据点形状
        plot.setRenderer(renderer);

        // 添加图表到窗口
        ChartPanel chartPanel = new ChartPanel(chart);
        chartPanel.setPreferredSize(new Dimension(800, 600));
        setContentPane(chartPanel);
    }

    // 更新图表中的数据点
    public static void updateChart(double cwnd_TS, double cwnd_HBW, double rwnd_TS, double rwnd_HBW) {
        // 添加新的数据点
        series1.add(iteration, cwnd_TS);
        series2.add(iteration, cwnd_HBW);
        series3.add(iteration, rwnd_TS);
        series4.add(iteration, rwnd_HBW);


        // 每次迭代增加
        iteration++;
    }
}
