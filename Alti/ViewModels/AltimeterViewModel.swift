import CoreLocation
import Foundation
import Observation

/// 海拔仪核心状态与传感器融合引擎（GPS + 气压计 + 地形 DEM 高程）
@MainActor
@Observable
final class AltimeterViewModel {
    // MARK: - Public Observed State

    var snapshot = AltitudeSnapshot()
    var calibration: CalibrationState?
    var locationAuthState: LocationAuthorizationState
    var barometerAvailability: BarometerAvailability

    var unit: AltitudeUnit {
        didSet { userDefaults.set(unit.rawValue, forKey: Keys.unit) }
    }

    var coordinateFormat: CoordinateFormat {
        didSet { userDefaults.set(coordinateFormat.rawValue, forKey: Keys.coordinateFormat) }
    }

    var isFetchingTerrain = false
    var terrainErrorMessage: String?
    var sensorErrorMessage: String?

    var inspectedPin: PinElevationQuery?
    var isInspectingPin = false
    var pinInspectErrorMessage: String?

    var isSimulatedMode: Bool
    var hapticTriggerCount: Int = 0

    // MARK: - Dependencies

    private let locationService: LocationServiceProtocol
    private let barometerService: BarometerServiceProtocol
    private let elevationService: ElevationServiceProtocol
    private let userDefaults: UserDefaults

    // MARK: - Internal Fusion State

    private var smoothedGPSAltitudeMeters: Double?
    private var lastTerrainQueryCoordinate: (lat: Double, lon: Double)?
    private var terrainFetchTask: Task<Void, Never>?
    private var pinFetchTask: Task<Void, Never>?
    private var hasUserManualCalibration = false
    private var lastWidgetSyncKey: String?

    private enum Keys {
        static let unit = "alti.preferredUnit"
        static let coordinateFormat = "alti.coordinateFormat"
    }

    // MARK: - Init

    init(
        locationService: LocationServiceProtocol,
        barometerService: BarometerServiceProtocol,
        elevationService: ElevationServiceProtocol,
        isSimulatedMode: Bool = false,
        userDefaults: UserDefaults = .standard
    ) {
        self.locationService = locationService
        self.barometerService = barometerService
        self.elevationService = elevationService
        self.isSimulatedMode = isSimulatedMode
        self.userDefaults = userDefaults

        self.locationAuthState = locationService.authorizationState
        self.barometerAvailability = barometerService.availability

        if let rawUnit = userDefaults.string(forKey: Keys.unit),
           let savedUnit = AltitudeUnit(rawValue: rawUnit) {
            self.unit = savedUnit
        } else {
            self.unit = .meters
        }

        if let rawFmt = userDefaults.string(forKey: Keys.coordinateFormat),
           let savedFmt = CoordinateFormat(rawValue: rawFmt) {
            self.coordinateFormat = savedFmt
        } else {
            self.coordinateFormat = .dms
        }

        bindServices()
    }

    /// 便捷工厂：真机用真实硬件，模拟器默认使用演示传感器
    static func makeDefault() -> AltimeterViewModel {
        #if targetEnvironment(simulator)
        return AltimeterViewModel(
            locationService: SimulatedLocationService(),
            barometerService: SimulatedBarometerService(),
            elevationService: RemoteElevationService(),
            isSimulatedMode: true
        )
        #else
        return AltimeterViewModel(
            locationService: CoreLocationService(),
            barometerService: CoreMotionBarometerService(),
            elevationService: RemoteElevationService(),
            isSimulatedMode: false
        )
        #endif
    }

    /// 预览用工厂（纯离线模拟，不依赖网络）
    static func makePreview() -> AltimeterViewModel {
        let vm = AltimeterViewModel(
            locationService: SimulatedLocationService(),
            barometerService: SimulatedBarometerService(),
            elevationService: SimulatedElevationService(),
            isSimulatedMode: true
        )
        vm.snapshot = AltitudeSnapshot(
            displayAltitudeMeters: 558.6,
            source: .fusedBarometer,
            verticalAccuracyMeters: 3.2,
            gpsAltitudeMeters: 559.1,
            gpsVerticalAccuracyMeters: 4.5,
            horizontalAccuracyMeters: 5.0,
            latitude: 39.9912,
            longitude: 116.1886,
            headingDegrees: 318,
            pressureHPa: 948.4,
            relativeAltitudeMeters: 4.6,
            absoluteBarometerAltitudeMeters: 558.2,
            absoluteBarometerAccuracyMeters: 3.1,
            terrainElevationMeters: 554.0,
            terrainProviderName: "Open-Meteo DEM",
            terrainUpdatedAt: Date()
        )
        vm.calibration = CalibrationState(
            referenceAltitudeMeters: 554.0,
            anchorRelativeAltitudeMeters: 0.0,
            anchorPressureHPa: 948.9,
            seaLevelPressureHPa: 1013.25,
            method: .terrainDEM,
            timestamp: Date()
        )
        return vm
    }

    // MARK: - Lifecycle

    func start() {
        locationService.startUpdating()
        barometerService.startUpdating()
    }

    func stop() {
        locationService.stopUpdating()
        barometerService.stopUpdating()
        terrainFetchTask?.cancel()
        pinFetchTask?.cancel()
    }

    func requestLocationPermission() {
        locationService.requestAuthorization()
    }

    // MARK: - Unit & Format Actions

    func toggleUnit() {
        unit = (unit == .meters) ? .feet : .meters
        hapticTriggerCount += 1
        syncWidgetSnapshot()
    }

    func toggleCoordinateFormat() {
        coordinateFormat = (coordinateFormat == .dms) ? .decimal : .dms
        hapticTriggerCount += 1
    }

    // MARK: - Calibration Actions

    /// 用当前地图 DEM 地形高程校准气压计
    @discardableResult
    func calibrateToTerrain() -> Bool {
        guard let terrain = snapshot.terrainElevationMeters else { return false }
        applyCalibration(referenceAltitudeMeters: terrain, method: .terrainDEM, isManual: true)
        return true
    }

    /// 用当前 GPS 海拔校准气压计
    @discardableResult
    func calibrateToGPS() -> Bool {
        guard let gps = snapshot.gpsAltitudeMeters,
              let vAcc = snapshot.gpsVerticalAccuracyMeters,
              vAcc >= 0 else {
            return false
        }
        applyCalibration(referenceAltitudeMeters: gps, method: .gpsLock, isManual: true)
        return true
    }

    /// 用户手动输入已知海拔（单位为米）进行校准
    func calibrateManually(altitudeMeters: Double) {
        applyCalibration(referenceAltitudeMeters: altitudeMeters, method: .manualAltitude, isManual: true)
    }

    /// 使用指定海平面参考气压 QNH（hPa）依据当前气压推算海拔并校准
    @discardableResult
    func calibrateWithQNH(seaLevelPressureHPa: Double) -> Bool {
        guard let currentPressure = snapshot.pressureHPa,
              let computedAltitude = AltitudeMath.barometricAltitudeMeters(
                pressureHPa: currentPressure,
                seaLevelPressureHPa: seaLevelPressureHPa
              ) else {
            return false
        }
        let anchorRel = snapshot.relativeAltitudeMeters ?? 0.0
        calibration = CalibrationState(
            referenceAltitudeMeters: computedAltitude,
            anchorRelativeAltitudeMeters: anchorRel,
            anchorPressureHPa: currentPressure,
            seaLevelPressureHPa: seaLevelPressureHPa,
            method: .manualQNH,
            timestamp: Date()
        )
        hasUserManualCalibration = true
        hapticTriggerCount += 1
        recomputeDisplayAltitude()
        return true
    }

    /// 用地图十字准星查到的地形高程校准当前气压计
    func calibrateToPin(_ pin: PinElevationQuery) {
        applyCalibration(referenceAltitudeMeters: pin.elevationMeters, method: .terrainDEM, isManual: true)
    }

    /// 清除手动校准，恢复自动融合
    func resetCalibration() {
        calibration = nil
        hasUserManualCalibration = false
        hapticTriggerCount += 1
        recomputeDisplayAltitude()
    }

    // MARK: - Terrain Elevation Fetching

    func refreshTerrainElevation(force: Bool = true) {
        guard let lat = snapshot.latitude, let lon = snapshot.longitude else { return }
        fetchTerrainElevation(latitude: lat, longitude: lon, forceRefresh: force)
    }

    /// 查询地图上任意坐标的 DEM 地形高程
    func inspectMapCoordinate(latitude: Double, longitude: Double) {
        pinFetchTask?.cancel()
        isInspectingPin = true
        pinInspectErrorMessage = nil

        pinFetchTask = Task { [weak self] in
            // 轻微防抖，避免地图拖动中高频请求
            try? await Task.sleep(nanoseconds: 280_000_000)
            guard !Task.isCancelled, let self else { return }
            do {
                let result = try await self.elevationService.fetchElevation(
                    latitude: latitude,
                    longitude: longitude,
                    forceRefresh: false
                )
                guard !Task.isCancelled else { return }
                self.inspectedPin = PinElevationQuery(
                    latitude: latitude,
                    longitude: longitude,
                    elevationMeters: result.elevationMeters,
                    providerName: result.providerName,
                    fetchedAt: result.fetchedAt
                )
                self.isInspectingPin = false
            } catch {
                guard !Task.isCancelled else { return }
                self.isInspectingPin = false
                self.pinInspectErrorMessage = error.localizedDescription
            }
        }
    }

    // MARK: - Computed Helpers for Views

    /// 相对校准点的高度变化（米）
    var relativeChangeSinceAnchorMeters: Double? {
        guard let currentRel = snapshot.relativeAltitudeMeters else { return nil }
        if let calibration {
            return currentRel - calibration.anchorRelativeAltitudeMeters
        }
        return currentRel
    }

    /// 当前推算或校准使用的 QNH 海平面参考气压
    var effectiveSeaLevelPressureHPa: Double {
        if let calibration {
            return calibration.seaLevelPressureHPa
        }
        if let pressure = snapshot.pressureHPa,
           let altitude = snapshot.displayAltitudeMeters,
           let inferred = AltitudeMath.inferredSeaLevelPressureHPa(
            pressureHPa: pressure,
            knownAltitudeMeters: altitude
           ) {
            return inferred
        }
        return CalibrationState.standardSeaLevelPressureHPa
    }

    // MARK: - Private Wiring & Sensor Fusion

    private func bindServices() {
        locationService.onAuthorizationChange = { [weak self] state in
            self?.locationAuthState = state
        }

        locationService.onLocationUpdate = { [weak self] reading in
            self?.handleLocationUpdate(reading)
        }

        locationService.onHeadingUpdate = { [weak self] degrees in
            self?.snapshot.headingDegrees = degrees
        }

        locationService.onError = { [weak self] message in
            self?.sensorErrorMessage = message
        }

        barometerService.onRelativeUpdate = { [weak self] reading in
            self?.handleRelativeBarometerUpdate(reading)
        }

        barometerService.onAbsoluteUpdate = { [weak self] reading in
            self?.handleAbsoluteBarometerUpdate(reading)
        }

        barometerService.onError = { [weak self] message in
            self?.sensorErrorMessage = message
        }
    }

    func handleLocationUpdate(_ reading: LocationReading) {
        snapshot.latitude = reading.latitude
        snapshot.longitude = reading.longitude
        snapshot.horizontalAccuracyMeters = reading.horizontalAccuracyMeters
        snapshot.gpsVerticalAccuracyMeters = reading.verticalAccuracyMeters

        if reading.hasValidVerticalFix {
            let alpha = AltitudeMath.adaptiveGpsAlpha(verticalAccuracyMeters: reading.verticalAccuracyMeters)
            let smoothed = AltitudeMath.lowPassFilter(
                previous: smoothedGPSAltitudeMeters,
                incoming: reading.altitudeMeters,
                alpha: alpha
            )
            let stabilized = AltitudeMath.stabilizeWithDeadband(
                previous: smoothedGPSAltitudeMeters,
                incoming: smoothed,
                deadbandMeters: 0.6
            )
            smoothedGPSAltitudeMeters = stabilized
            snapshot.gpsAltitudeMeters = stabilized

            // 若尚未手动校准且气压计已在线，遇到高精度 GPS 时自动锚定气压计基准
            if !hasUserManualCalibration && calibration == nil && reading.verticalAccuracyMeters <= 10,
               snapshot.relativeAltitudeMeters != nil {
                applyCalibration(referenceAltitudeMeters: stabilized, method: .gpsLock, isManual: false)
            }
        }

        maybeTriggerTerrainRefresh(latitude: reading.latitude, longitude: reading.longitude)
        recomputeDisplayAltitude()
    }

    func handleRelativeBarometerUpdate(_ reading: BarometerRelativeReading) {
        snapshot.relativeAltitudeMeters = reading.relativeAltitudeMeters
        snapshot.pressureHPa = reading.pressureHPa

        // 若气压计刚上线，但之前已有高精度 GPS 或地形高程，自动建立融合锚点
        if !hasUserManualCalibration && calibration == nil {
            if let gps = snapshot.gpsAltitudeMeters,
               let vAcc = snapshot.gpsVerticalAccuracyMeters,
               vAcc >= 0 && vAcc <= 12 {
                applyCalibration(referenceAltitudeMeters: gps, method: .gpsLock, isManual: false)
                return
            } else if let terrain = snapshot.terrainElevationMeters {
                applyCalibration(referenceAltitudeMeters: terrain, method: .terrainDEM, isManual: false)
                return
            }
        }

        recomputeDisplayAltitude()
    }

    func handleAbsoluteBarometerUpdate(_ reading: BarometerAbsoluteReading) {
        snapshot.absoluteBarometerAltitudeMeters = reading.altitudeMeters
        snapshot.absoluteBarometerAccuracyMeters = reading.accuracyMeters
        recomputeDisplayAltitude()
    }

    private func applyCalibration(
        referenceAltitudeMeters: Double,
        method: CalibrationMethod,
        isManual: Bool
    ) {
        let anchorRel = snapshot.relativeAltitudeMeters ?? 0.0
        let pressure = snapshot.pressureHPa
        let inferredQNH = pressure.flatMap {
            AltitudeMath.inferredSeaLevelPressureHPa(
                pressureHPa: $0,
                knownAltitudeMeters: referenceAltitudeMeters
            )
        } ?? CalibrationState.standardSeaLevelPressureHPa

        calibration = CalibrationState(
            referenceAltitudeMeters: referenceAltitudeMeters,
            anchorRelativeAltitudeMeters: anchorRel,
            anchorPressureHPa: pressure,
            seaLevelPressureHPa: inferredQNH,
            method: method,
            timestamp: Date()
        )
        if isManual {
            hasUserManualCalibration = true
            hapticTriggerCount += 1
        }
        recomputeDisplayAltitude()
    }

    private func recomputeDisplayAltitude() {
        // 1. 优先：已校准的气压计融合读数（响应丝滑、室内外均稳定）
        if let calibration, let relative = snapshot.relativeAltitudeMeters {
            snapshot.displayAltitudeMeters = AltitudeMath.fusedAltitudeMeters(
                calibration: calibration,
                currentRelativeAltitudeMeters: relative
            )
            snapshot.source = .fusedBarometer
            switch calibration.method {
            case .manualAltitude:
                snapshot.verticalAccuracyMeters = 1.5
            case .manualQNH:
                snapshot.verticalAccuracyMeters = 3.0
            case .terrainDEM:
                snapshot.verticalAccuracyMeters = 3.5
            case .gpsLock:
                snapshot.verticalAccuracyMeters = min(snapshot.gpsVerticalAccuracyMeters ?? 6.0, 6.0)
            }
            syncWidgetSnapshot()
            return
        }

        // 2. 次选：iOS 15+ CoreMotion 硬件绝对海拔融合（精度合理时）
        if let absAlt = snapshot.absoluteBarometerAltitudeMeters,
           (snapshot.absoluteBarometerAccuracyMeters ?? 10.0) <= 25.0 {
            snapshot.displayAltitudeMeters = absAlt
            snapshot.source = .absoluteBarometer
            snapshot.verticalAccuracyMeters = snapshot.absoluteBarometerAccuracyMeters
            syncWidgetSnapshot()
            return
        }

        // 3. 再次：可信室外 GPS 卫星垂直海拔（精度 ≤ 35m）
        if let gpsAlt = snapshot.gpsAltitudeMeters,
           let vAcc = snapshot.gpsVerticalAccuracyMeters,
           vAcc >= 0 && vAcc <= 35.0 {
            snapshot.displayAltitudeMeters = gpsAlt
            snapshot.source = .gpsOnly
            snapshot.verticalAccuracyMeters = vAcc
            syncWidgetSnapshot()
            return
        }

        // 4. 室内/高楼 GPS 精度差于 ±35m 或无卫星高度时，自动优先展示稳定的地图 DEM 地形高程
        if let terrain = snapshot.terrainElevationMeters {
            snapshot.displayAltitudeMeters = terrain
            snapshot.source = .terrainFallback
            snapshot.verticalAccuracyMeters = 10.0
            syncWidgetSnapshot()
            return
        }

        // 5. 离线且尚无地形高程时，退回强阻尼弱 GPS
        if let gpsAlt = snapshot.gpsAltitudeMeters,
           let vAcc = snapshot.gpsVerticalAccuracyMeters,
           vAcc >= 0 {
            snapshot.displayAltitudeMeters = gpsAlt
            snapshot.source = .gpsOnly
            snapshot.verticalAccuracyMeters = vAcc
            syncWidgetSnapshot()
            return
        }

        snapshot.displayAltitudeMeters = nil
        snapshot.source = .acquiring
        snapshot.verticalAccuracyMeters = nil
    }

    private func syncWidgetSnapshot() {
        guard let altitude = snapshot.displayAltitudeMeters else { return }
        let key = "\(unit.formatInteger(meters: altitude))|\(unit.rawValue)|\(snapshot.source.rawValue)"
        guard key != lastWidgetSyncKey else { return }
        lastWidgetSyncKey = key

        let payload = WidgetAltitudePayload(
            altitudeMeters: altitude,
            unitRawValue: unit.rawValue,
            sourceTitle: snapshot.source.title,
            accuracyMeters: snapshot.verticalAccuracyMeters,
            gpsAltitudeMeters: snapshot.gpsAltitudeMeters,
            terrainElevationMeters: snapshot.terrainElevationMeters,
            updatedAt: Date(),
            statusNote: snapshot.isIndoorTerrainFallback ? "室内地形高程" : nil
        )
        WidgetSharedStore.save(payload)
        WidgetSharedStore.reloadTimelines()
    }

    private func maybeTriggerTerrainRefresh(latitude: Double, longitude: Double) {
        if let last = lastTerrainQueryCoordinate {
            let moved = AltitudeMath.distanceMeters(
                lat1: last.lat, lon1: last.lon,
                lat2: latitude, lon2: longitude
            )
            guard moved >= 50.0 else { return }
        }
        fetchTerrainElevation(latitude: latitude, longitude: longitude, forceRefresh: false)
    }

    private func fetchTerrainElevation(latitude: Double, longitude: Double, forceRefresh: Bool) {
        terrainFetchTask?.cancel()
        lastTerrainQueryCoordinate = (latitude, longitude)
        isFetchingTerrain = true
        terrainErrorMessage = nil

        terrainFetchTask = Task { [weak self] in
            guard let self else { return }
            do {
                let result = try await self.elevationService.fetchElevation(
                    latitude: latitude,
                    longitude: longitude,
                    forceRefresh: forceRefresh
                )
                guard !Task.isCancelled else { return }
                self.snapshot.terrainElevationMeters = result.elevationMeters
                self.snapshot.terrainProviderName = result.providerName
                self.snapshot.terrainUpdatedAt = result.fetchedAt
                self.isFetchingTerrain = false

                // 室内 GPS 垂直精度差或缺失时，自动用地形高程锚定气压计
                let gpsWeak = (self.snapshot.gpsVerticalAccuracyMeters ?? -1) < 0
                    || (self.snapshot.gpsVerticalAccuracyMeters ?? 999) > 20
                if !self.hasUserManualCalibration && self.calibration == nil && gpsWeak,
                   self.snapshot.relativeAltitudeMeters != nil {
                    self.applyCalibration(
                        referenceAltitudeMeters: result.elevationMeters,
                        method: .terrainDEM,
                        isManual: false
                    )
                } else {
                    self.recomputeDisplayAltitude()
                }
            } catch {
                guard !Task.isCancelled else { return }
                self.isFetchingTerrain = false
                self.terrainErrorMessage = error.localizedDescription
            }
        }
    }
}
