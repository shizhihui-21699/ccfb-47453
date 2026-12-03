package com.lifting.domain;

import java.util.ArrayList;
import java.util.List;

/** 起重性能表中的一个（作业半径 m, 额定起重量 t）数据点。 */
public record RadiusCapacity(double radiusM, double capacityT) {
}
