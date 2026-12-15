import Foundation

/// Helpers that keep the demo data identical to the Android app, which derives it from JVM hashes.
extension String {
    /// The JVM's `String.hashCode()`.
    var javaHash: Int32 { utf16.reduce(Int32(0)) { $0 &* 31 &+ Int32($1) } }
}

/// A remainder that is never negative, as Kotlin's `mod`.
func floorMod(_ value: Int, _ n: Int) -> Int { ((value % n) + n) % n }

func now() -> Int { Int(Date().timeIntervalSince1970 * 1000) }

protocol Copyable {}
extension Copyable {
    /// A changed copy, as Kotlin's `copy`.
    func with(_ change: (inout Self) -> Void) -> Self {
        var next = self
        change(&next)
        return next
    }
}

extension Comparable {
    func clamped(_ low: Self, _ high: Self) -> Self { min(max(self, low), high) }
}

/// Kotlin's seeded `Random`, so a drive's events match on both platforms.
struct SeededRandom {
    private var x: Int32, y: Int32, z: Int32 = 0, w: Int32 = 0, v: Int32, addend: Int32

    init(seed: Int32) {
        let high = seed >> 31
        x = seed
        y = high
        v = ~seed
        addend = (seed << 10) ^ Int32(bitPattern: UInt32(bitPattern: high) >> 4)
        for _ in 0..<64 { _ = nextInt() }
    }

    mutating func nextInt() -> Int32 {
        var t = x
        t ^= Int32(bitPattern: UInt32(bitPattern: t) >> 2)
        x = y
        y = z
        z = w
        let last = v
        w = last
        t = (t ^ (t << 1)) ^ last ^ (last << 4)
        v = t
        addend = addend &+ 362_437
        return t &+ addend
    }

    private mutating func bits(_ count: UInt32) -> Int32 {
        Int32(bitPattern: UInt32(bitPattern: nextInt()) >> (32 - count))
    }

    /// Uniform in `0..<bound` for a bound that is not a power of two.
    mutating func nextInt(until bound: Int32) -> Int {
        while true {
            let value = bits(31)
            let rest = value % bound
            if value &- rest &+ (bound - 1) >= 0 { return Int(rest) }
        }
    }

    mutating func nextFloat() -> Float { Float(bits(24)) / Float(1 << 24) }
}
