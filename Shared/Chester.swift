import Foundation

/// Step heights supported by the Chester Step Test.
enum StepHeight: Int, CaseIterable, Identifiable {
    case cm15 = 15, cm20 = 20, cm25 = 25, cm30 = 30

    var id: Int { rawValue }

    /// Oxygen cost (ml/kg/min) of stages 1–5 at this step height.
    var costs: [Double] {
        switch self {
        case .cm15: return [11, 14, 18, 21, 25]
        case .cm20: return [12, 17, 21, 25, 29]
        case .cm25: return [14, 19, 24, 28, 33]
        case .cm30: return [16, 21, 27, 32, 37]
        }
    }
}

/// How the age-predicted maximum heart rate is worked out.
enum MaxHRFormula: String, CaseIterable, Identifiable {
    case tanakaOver40     // default: 220 − age up to 39, Tanaka from 40
    case classic          // 220 − age
    case tanaka           // 208 − 0.7 × age

    var id: String { rawValue }

    var title: String {
        switch self {
        case .classic: return "220 − age"
        case .tanaka: return "Tanaka (208 − 0.7 × age)"
        case .tanakaOver40: return "Automatic by age"
        }
    }

    /// Plain-English line saying which formula applies at this age.
    func explain(age: Int) -> String {
        let usesTanaka = self == .tanaka || (self == .tanakaOver40 && age >= 40)
        if usesTanaka {
            return "Age \(age): Tanaka, 208 − 0.7 × \(age) = \(maxHR(age: age)) bpm."
        }
        return "Age \(age): 220 − \(age) = \(maxHR(age: age)) bpm."
    }

    var detail: String {
        switch self {
        case .classic: return "220 − age at every age."
        case .tanaka: return "Tanaka (208 − 0.7 × age) at every age."
        case .tanakaOver40: return "Under 40 uses 220 − age. From 40 uses Tanaka (208 − 0.7 × age). This switches automatically from your age."
        }
    }

    func maxHR(age: Int) -> Int {
        let tanaka = Int((208 - 0.7 * Double(age)).rounded())
        switch self {
        case .classic: return 220 - age
        case .tanaka: return tanaka
        case .tanakaOver40: return age >= 40 ? tanaka : 220 - age
        }
    }
}

enum Chester {
    static let stepRates = [15, 20, 25, 30, 35]   // steps per minute, stages 1–5
    static let stageSeconds: Double = 120
    static let defaultStandard = 42.3             // common UK firefighter standard, ml/kg/min

    static func maxHR(age: Int, formula: MaxHRFormula = .classic) -> Int { formula.maxHR(age: age) }
    static func stopHR(age: Int, formula: MaxHRFormula = .classic) -> Int {
        Int((Double(maxHR(age: age, formula: formula)) * 0.8).rounded())
    }

    struct Result: Equatable {
        var vo2max: Double
        var slope: Double
        var intercept: Double
        var pointsUsed: Int
        var r2: Double
    }

    /// Line of best fit through (oxygen cost, heart rate), extended to age-predicted max heart rate.
    static func estimate(age: Int, height: StepHeight, stageHR: [Int?],
                         formula: MaxHRFormula = .classic) -> Result? {
        let costs = height.costs
        var pts: [(x: Double, y: Double)] = []
        for i in 0..<min(5, stageHR.count) {
            if let hr = stageHR[i], hr > 0 { pts.append((costs[i], Double(hr))) }
        }
        guard pts.count >= 2 else { return nil }
        let n = Double(pts.count)
        let mx = pts.reduce(0) { $0 + $1.x } / n
        let my = pts.reduce(0) { $0 + $1.y } / n
        var sxy = 0.0, sxx = 0.0, syy = 0.0
        for p in pts {
            sxy += (p.x - mx) * (p.y - my)
            sxx += (p.x - mx) * (p.x - mx)
            syy += (p.y - my) * (p.y - my)
        }
        guard sxx > 0 else { return nil }
        let slope = sxy / sxx
        guard slope > 0 else { return nil }
        let intercept = my - slope * mx
        let vo2 = (Double(maxHR(age: age, formula: formula)) - intercept) / slope
        let r2 = syy > 0 ? (sxy * sxy) / (sxx * syy) : 1
        return Result(vo2max: vo2, slope: slope, intercept: intercept, pointsUsed: pts.count, r2: r2)
    }
}
