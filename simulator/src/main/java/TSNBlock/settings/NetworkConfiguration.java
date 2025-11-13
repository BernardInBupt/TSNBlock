/*
 * Copyright 2019 Distributed Systems Group
 *
 * <p>Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * <p>http://www.apache.org/licenses/LICENSE-2.0
 *
 * <p>Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package TSNBlock.settings;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The type Network configuration allows to configure network latency and bandwidth.
 */
public class NetworkConfiguration {
  /**
   * Regions where nodes can exist.
   */
  public static final List<String> REGION_LIST = new ArrayList<>(
      Arrays.asList("NORTH_AMERICA", "EUROPE", "SOUTH_AMERICA", "ASIA_PACIFIC", "JAPAN",
                    "AUSTRALIA"
      ));

  /**
   * LATENCY[i][j] is average latency from REGION_LIST[i] to REGION_LIST[j]
   * Unit: millisecond, for year 2015
   */
  private static final long[][] LATENCY_2015 = {
      {36, 119, 255, 310, 154, 208},
      {119, 12, 221, 242, 266, 350},
      {255, 221, 137, 347, 256, 269},
      {310, 242, 347, 99, 172, 278},
      {154, 266, 256, 172, 9, 163},
      {208, 350, 269, 278, 163, 22}
  };
  /**
   * LATENCY[i][j] is average latency from REGION_LIST[i] to REGION_LIST[j]
   * Unit: millisecond, for year 2019
   */
  private static final long[][] LATENCY_2019 = {
      {32, 124, 184, 198, 151, 189},
      {124, 11, 227, 237, 252, 294},
      {184, 227, 88, 325, 301, 322},
      {198, 237, 325, 85, 58, 198},
      {151, 252, 301, 58, 12, 126},
      {189, 294, 322, 198, 126, 16}
  };



  /**
   * List of download bandwidth assigned to each region, and last element is Inter-regional
   * bandwidth. (unit: bit per second) for year 2015
   */
  private static final long[] DOWNLOAD_BANDWIDTH_2015 = {
      25000000, 24000000, 6500000, 10000000,
      17500000, 14000000, 6 * 1000000
  };
  /**
   * List of download bandwidth assigned to each region, and last element is Inter-regional
   * bandwidth. (unit: bit per second) for year 2019
   */
  private static final long[] DOWNLOAD_BANDWIDTH_2019 = {
      52*1000*1000, 40*1000*1000, 18*1000*1000, 22800*1000,
      22800*1000, 29900*1000, 6 * 1000*1000
  };


  /**
   * List of upload bandwidth assigned to each region. (unit: bit per second), and last element
   * is Inter-regional bandwidth for year 2015
   */
  private static final long[] UPLOAD_BANDWIDTH_2015 = {
      4700000, 8100000, 1800000, 5300000,
      3400000, 5200000, 6 * 1000000
  };
  /**
   * List of upload bandwidth assigned to each region. (unit: bit per second), and last element
   * is Inter-regional bandwidth for year 2019
   */
  private static final long[] UPLOAD_BANDWIDTH_2019 = {
      19200000, 20700000, 5800000, 15700000,
      10200000, 11300000, 6 * 1000000
  };


  /**
   * Region distribution Bitcoin 2015.
   */
  private static final double[] REGION_DISTRIBUTION_BITCOIN_2015 = {
      0.3869, 0.5159, 0.0113,
      0.0574, 0.0119, 0.0166
  };

  /**
   * Region distribution Bitcoin 2019.
   */
  private static final double[] REGION_DISTRIBUTION_BITCOIN_2019 = {
      0.3316, 0.4998, 0.0090,
      0.1177, 0.0224, 0.0195
  };

  /**
   * Region distribution Litecoin.
   */
  //TODO year
  private static final double[] REGION_DISTRIBUTION_LITECOIN = {
      0.3661, 0.4791, 0.0149, 0.1022, 0.0238, 0.0139
  };

  /**
   * Region distribution Dogecoin.
   */
  //TODO year
  private static final double[] REGION_DISTRIBUTION_DOGECOIN = {
      0.3924, 0.4879, 0.0212, 0.0697, 0.0106, 0.0182
  };



  /**
   * The cumulative distribution of number of outbound links for Bitcoin 2015.
   */
  private static final double[] DEGREE_DISTRIBUTION_BITCOIN_2015 = {
      0.025, 0.050, 0.075, 0.10, 0.20, 0.30, 0.40, 0.50, 0.60, 0.70, 0.80, 0.85, 0.90, 0.95, 0.97,
      0.97, 0.98, 0.99, 0.995, 1.0
  };

  /**
   * The cumulative distribution of number of outbound links for ethereum.
   */
  private static final double[] DEGREE_DISTRIBUTION_ETHEREUM_CUSTOM = {
          0.005,          0.010,          0.015,          0.020,          0.025,
          0.030,          0.035,          0.040,          0.045,          0.050,
          0.060,          0.070,          0.080,          0.090,          0.100,
          0.110,          0.120,          0.130,          0.140,          0.150,
          0.170,          0.190,          0.210,          0.230,          0.250,
          0.270,          0.290,          0.320,          0.350,          0.380,
          0.410,          0.440,          0.480,          0.530,          0.590,
          0.650,          0.700,          0.740,          0.770,          0.800,
          0.830,          0.850,          0.870,          0.890,          0.910,
          0.930,          0.940,          0.950,          0.960,          0.970,
          0.975,          0.980,          0.985,          0.990,          0.995,          1.000
  };
  /**
   * The cumulative distribution of number of outbound links for ethereum.
   */
  private static final double[] DEGREE_DISTRIBUTION_ETHEREUM_LOW = {
          0.005,          0.010,          0.015,          0.020,          0.025,
          0.035,          0.045,          0.055,          0.070,          0.085,
          0.100,          0.120,          0.140,          0.160,          0.190,
          0.220,          0.260,          0.260,          0.310,          0.310,
          0.370,          0.440,          0.520,          0.620,          0.710,
          0.790,          0.860,          0.960,          0.970,          0.980,
          0.990,          0.995,          1.000
 };

  /**
   * The cumulative distribution of number of outbound links for Litecoin.
   */
  //TODO year
  private static final double[] DEGREE_DISTRIBUTION_LITECOIN = {
      0.01, 0.02, 0.04, 0.07, 0.09, 0.14, 0.20, 0.28, 0.39, 0.5, 0.6, 0.69, 0.76, 0.81, 0.85, 0.87,
      0.89, 0.92, 0.93, 1.0
  };

  /**
   * The cumulative distribution of number of outbound links for Dogecoin.
   */
  private static final double[] DEGREE_DISTRIBUTION_DOGECOIN = {
      0.00, 0.00, 0.00, 0.00, 0.00, 0.00, 0.00, 1.0, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00,
      1.00, 1.00, 1.00, 1.0
  };

    // /**
    //  * 链路延迟的分布 8均值 3sigma的正态 但是数值还要乘以DELAYCOEFFICIENT
    //  */
    // public static final double[] LINKDELAY_DISTRIBUTION = {
    //         0.0038,    0.0047,    0.0056,    0.0068,    0.0082,    0.0098,    0.0117,    0.0139,    0.0164,    0.0194,    0.0228,    0.0266,    0.0310,    0.0359,    0.0415,    0.0478,    0.0548,
    //         0.0626,    0.0712,    0.0808,    0.0912,    0.1026,    0.1151,    0.1285,    0.1431,    0.1587,    0.1753,    0.1931,    0.2119,    0.2317,    0.2525,    0.2743,    0.2969,    0.3204,
    //         0.3446,    0.3694,    0.3949,    0.4207,    0.4470,    0.4734,    0.5000,    0.5266,    0.5530,    0.5793,    0.6051,    0.6306,    0.6554,    0.6796,    0.7031,    0.7257,    0.7475,
    //         0.7683,    0.7881,    0.8069,    0.8247,    0.8413,    0.8569,    0.8715,    0.8849,    0.8974,    0.9088,    0.9192,    0.9288,    0.9374,    0.9452,    0.9522,    0.9585,    0.9641,
    //         0.9690,    0.9734,    0.9772,    0.9806,    0.9836,    0.9861,    0.9883,    0.9902,    0.9918,    0.9932,    0.9944,    0.9953,    0.9962,    0.9969,    0.9974,    0.9979,    0.9983,
    //         0.9987,    0.9989,    0.9991,    0.9993,    0.9995,    0.9996,    0.9997,    0.9997,    0.9998,    0.9998,    0.9999,    0.9999,    0.9999,    0.9999,    1.0000
    // };
    // /**
    //  * 链路延迟的分布 10均值 5sigma的正态 的 0:0.1:20 但是数值还要乘以DELAYCOEFFICIENT 1 - 100
    //  */
    // public static final double[] LINKDELAY_DISTRIBUTION = {
    //
    //         0.0228,    0.0250,    0.0274,    0.0301,    0.0329,    0.0359,    0.0392,    0.0427,    0.0465,    0.0505,    0.0548,    0.0594,    0.0643,    0.0694,    0.0749,    0.0808,
    //         0.0869,    0.0934,    0.1003,    0.1075,    0.1151,    0.1230,    0.1314,    0.1401,    0.1492,    0.1587,    0.1685,    0.1788,    0.1894,    0.2005,    0.2119,    0.2236,
    //         0.2358,    0.2483,    0.2611,    0.2743,    0.2877,    0.3015,    0.3156,    0.3300,    0.3446,    0.3594,    0.3745,    0.3897,    0.4052,    0.4207,    0.4364,    0.4522,
    //         0.4681,    0.4840,    0.5000,    0.5160,    0.5319,    0.5478,    0.5636,    0.5793,    0.5948,    0.6103,    0.6255,    0.6406,    0.6554,    0.6700,    0.6844,    0.6985,
    //         0.7123,    0.7257,    0.7389,    0.7517,    0.7642,    0.7764,    0.7881,    0.7995,    0.8106,    0.8212,    0.8315,    0.8413,    0.8508,    0.8599,    0.8686,    0.8770,
    //         0.8849,    0.8925,    0.8997,    0.9066,    0.9131,    0.9192,    0.9251,    0.9306,    0.9357,    0.9406,    0.9452,    0.9495,    0.9535,    0.9573,    0.9608,    0.9641,
    //         0.9671,    0.9699,    0.9726,    1.0
    // };
    /**
     * 链路延迟的分布 10均值 5sigma的正态 的 0:0.1:20 但是数值还要乘以DELAYCOEFFICIENT 1 - 100
     */
    // 100个
    public static final double[] LINKDELAY_DISTRIBUTION = {
            0.02,      0.04,      0.06,      0.0694,    0.0749,    0.0808,    0.0869,    0.0934,    0.1003,    0.1075,    0.1151,    0.1230,    0.1314,    0.1401,    0.1492,    0.1587,
            0.1685,    0.1788,    0.1894,    0.2005,    0.2119,    0.2236,    0.2358,    0.2483,    0.2611,    0.2743,    0.2877,    0.3015,    0.3156,    0.3300,    0.3446,    0.3594,
            0.3745,    0.3897,    0.4052,    0.4207,    0.4364,    0.4522,    0.4681,    0.4840,    0.5000,    0.5160,    0.5319,    0.5478,    0.5636,    0.5793,    0.5948,    0.6103,
            0.6255,    0.6406,    0.6554,    0.6700,    0.6844,    0.6985,    0.7123,    0.7257,    0.7389,    0.7517,    0.7642,    0.7764,    0.7881,    0.7995,    0.8106,    0.8212,
            0.8315,    0.8413,    0.8508,    0.8599,    0.8686,    0.8770,    0.8849,    0.8925,    0.8997,    0.9066,    0.9131,    0.9192,    0.9251,    0.9306,    0.9357,    0.9406,
            0.9452,    0.9495,    0.9535,    0.9573,    0.9608,    0.9641,    0.9671,    0.9699,    0.9726,    0.9750,    0.9772,    0.9793,    0.9812,    0.9830,    0.9846,    0.9861,
            0.9875,    0.9887,    0.9898,    1.0
    };

    // 100个
    public static final double[] NETDEV_LINKDELAY_DISTRIBUTION = {
            0.02,      0.04,      0.06,      0.0694,    0.0749,    0.0808,    0.0869,    0.0934,    0.1003,    0.1075,    0.1151,    0.1230,    0.1314,    0.1401,    0.1492,    0.1587,
            0.1685,    0.1788,    0.1894,    0.2005,    0.2119,    0.2236,    0.2358,    0.2483,    0.2611,    0.2743,    0.2877,    0.3015,    0.3156,    0.3300,    0.3446,    0.3594,
            0.3745,    0.3897,    0.4052,    0.4207,    0.4364,    0.4522,    0.4681,    0.4840,    0.5000,    0.5160,    0.5319,    0.5478,    0.5636,    0.5793,    0.5948,    0.6103,
            0.6255,    0.6406,    0.6554,    0.6700,    0.6844,    0.6985,    0.7123,    0.7257,    0.7389,    0.7517,    0.7642,    0.7764,    0.7881,    0.7995,    0.8106,    0.8212,
            0.8315,    0.8413,    0.8508,    0.8599,    0.8686,    0.8770,    0.8849,    0.8925,    0.8997,    0.9066,    0.9131,    0.9192,    0.9251,    0.9306,    0.9357,    0.9406,
            0.9452,    0.9495,    0.9535,    0.9573,    0.9608,    0.9641,    0.9671,    0.9699,    0.9726,    0.9750,    0.9772,    0.9793,    0.9812,    0.9830,    0.9846,    0.9861,
            0.9875,    0.9887,    0.9898,    1.0
    };
    // public static final double[] NETDEV_LINKDELAY_DISTRIBUTION = {
    //         0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,
    //         0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,
    //         0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,
    //         0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,
    //         0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,
    //         0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,
    //
    //         0.0038,    0.0047,    0.0056,    0.0068,    0.0082,    0.0098,    0.0117,    0.0139,    0.0164,    0.0194,    0.0228,    0.0266,    0.0310,    0.0359,    0.0415,    0.0478,    0.0548,
    //         0.0626,    0.0712,    0.0808,    0.0912,    0.1026,    0.1151,    0.1285,    0.1431,    0.1587,    0.1753,    0.1931,    0.2119,    0.2317,    0.2525,    0.2743,    0.2969,    0.3204,
    //         0.3446,    0.3694,    0.3949,    0.4207,    0.4470,    0.4734,    0.5000,    0.5266,    0.5530,    0.5793,    0.6051,    0.6306,    0.6554,    0.6796,    0.7031,    0.7257,    0.7475,
    //         0.7683,    0.7881,    0.8069,    0.8247,    0.8413,    0.8569,    0.8715,    0.8849,    0.8974,    0.9088,    0.9192,    0.9288,    0.9374,    0.9452,    0.9522,    0.9585,    0.9641,
    //         0.9690,    0.9734,    0.9772,    0.9806,    0.9836,    0.9861,    0.9883,    0.9902,    0.9918,    0.9932,    0.9944,    0.9953,    0.9962,    0.9969,    0.9974,    0.9979,    0.9983,
    //         0.9987,    0.9989,    0.9991,    0.9993,    0.9995,    0.9996,    0.9997,    0.9997,    0.9998,    0.9998,    0.9999,    0.9999,    0.9999,    0.9999,    1.0000
    // };
    // public static final double[] NETDEV_LINKDELAY_DISTRIBUTION = {//正态50点
    //         0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,
    //         0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,
    //         0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,
    //         0.0038,    0.0056,    0.0082,    0.0117,    0.0164,    0.0228,    0.0310,    0.0415,    0.0548,    0.0712,    0.0912,    0.1151,    0.1431,    0.1753,    0.2119,    0.2525,    0.2969,
    //         0.3446,    0.3949,    0.4470,    0.5000,    0.5530,    0.6051,    0.6554,    0.7031,    0.7475,    0.7881,    0.8247,    0.8569,    0.8849,    0.9088,    0.9288,    0.9452,    0.9585,
    //         0.9690,    0.9772,    0.9836,    0.9883,    0.9918,    0.9944,    0.9962,    0.9974,    0.9983,    0.9989,    0.9993,    0.9996,    0.9997,    0.9998,    0.9999,    1.0000
    // };
    // public static final double[] NETDEV_LINKDELAY_DISTRIBUTION = {
    //         0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,
    //         0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,    0.0000,
    //         0.0038,    0.0068,    0.0117,    0.0194,    0.0310,    0.0478,    0.0712,    0.1026,    0.1431,    0.1931,    0.2525,    0.3204,    0.3949,    0.4734,    0.5530,    0.6306,    0.7031,
    //         0.7683,    0.8247,    0.8715,    0.9088,    0.9374,    0.9585,    0.9734,    0.9836,    0.9902,    0.9944,    0.9969,    0.9983,    0.9991,    0.9996,    0.9998,    0.9999,    1.0000
    // };
    public static final double DELAYCOEFFICIENT = 0.001;// 所有链路延迟的系数 0.001对应0-100
    public static final double TERMINAL_DELAYBASELEVEL = 10; // 终端链路延迟最小值
    public static final double NETDELAYCOEFFICIENT = 0.33;//曾用于改变交换机连接的期望

    // public static final double[] LINKDELAY_DISTRIBUTION = {
    //         0.005,          0.010,          0.015,          0.020,          0.025,
    //         0.030,          0.035,          0.040,          0.045,          0.050,
    //         0.060,          0.070,          0.080,          0.090,          0.100,
    //         0.110,          0.120,          0.130,          0.140,          0.150,
    //         0.170,          0.190,          0.210,          0.230,          0.250,
    //         0.270,          0.290,          0.320,          0.350,          0.380,
    //         0.410,          0.440,          0.480,          0.530,          0.590,
    //         0.650,          0.700,          0.740,          0.770,          0.800,
    //         0.830,          0.850,          0.870,          0.890,          0.910,
    //         0.930,          0.940,          0.950,          0.960,          0.970,
    //         0.975,          0.980,          0.985,          0.990,          0.995,          1.000
    // };
    /**
     * TODO 一个区域大小的分布，待确认
     */
    // public static final double[] REGIONSIZE_DISTRIBUTION = {
    //         0.005,      0.01,       0.02,       0.05,       0.08,
    //         0.11,       0.15,       0.20,       0.25,       0.30,
    //         0.40,       0.50,       0.60,       0.70,       0.75,
    //         0.80,       0.85,       0.89,       0.92,       0.95,
    //         0.96,       0.97,       0.98,       0.99,       0.995,         1.000
    // };
    public static final double[] REGIONSIZE_DISTRIBUTION = {
            0.01,      0.1,       0.3,        0.6,       0.85,
            0.9,       0.95,       1.0
    };// 1-7
    int N = 10; // 节点数
    int M = 15; // 边数，必须 >= (N - 1) 保证连通性，<N*N-1避免重边自环
    // {
    //         0.005,          0.010,          0.015,          0.020,          0.025,
    //         0.030,          0.035,          0.040,          0.045,          0.050,
    //         0.060,          0.070,          0.080,          0.090,          0.100,
    //         0.110,          0.120,          0.130,          0.140,          0.150,
    //         0.170,          0.190,          0.210,          0.230,          0.250,
    //         0.270,          0.290,          0.320,          0.350,          0.380,
    //         0.410,          0.440,          0.480,          0.530,          0.590,
    //         0.650,          0.700,          0.740,          0.770,          0.800,
    //         0.830,          0.850,          0.870,          0.890,          0.910,
    //         0.930,          0.940,          0.950,          0.960,          0.970,
    //         0.975,          0.980,          0.985,          0.990,          0.995,          1.000
    // };
  /**
   * List of latency assigned to each region. (unit: millisecond)
   */
  public static final long[][] LATENCY = LATENCY_2019;
  /**
   * List of download bandwidth assigned to each region, and last element is Inter-regional
   * bandwidth. (unit: bit per second)
   */
  public static final long[] DOWNLOAD_BANDWIDTH = DOWNLOAD_BANDWIDTH_2019;
  /**
   * List of upload bandwidth assigned to each region. (unit: bit per second), and last element
   * is Inter-regional bandwidth.
   */
  public static final long[] UPLOAD_BANDWIDTH = UPLOAD_BANDWIDTH_2019;
  /**
   * The distribution of node's region. Each value means the rate of the number of nodes in the
   * corresponding region to the number of all nodes.
   */
  public static final double[] REGION_DISTRIBUTION = REGION_DISTRIBUTION_BITCOIN_2019;
  /**
   * The cumulative distribution of number of outbound links. Cf. Andrew Miller et al.,
   * "Discovering bitcoin's public topology and influential nodes", 2015.
   */
  public static final double[] DEGREE_DISTRIBUTION = DEGREE_DISTRIBUTION_ETHEREUM_LOW;
  public static final String DEGREE_DISTRIBUTION_NAME = "DEGREE_DISTRIBUTION_ETHEREUM_LOW";
//  public static final double[] DEGREE_DISTRIBUTION = DEGREE_DISTRIBUTION_ETHEREUM_CUSTOM;
//  public static final String DEGREE_DISTRIBUTION_NAME = "DEGREE_DISTRIBUTION_ETHEREUM_CUSTOM";
//  public static final double[] DEGREE_DISTRIBUTION = DEGREE_DISTRIBUTION_BITCOIN_2015;
//  public static final String DEGREE_DISTRIBUTION_NAME = "DEGREE_DISTRIBUTION_BITCOIN_2015";
}