import Foundation
import CoreLocation

@objc public class LocationService: NSObject, CLLocationManagerDelegate {

    private let manager = CLLocationManager()
    private var locationCallback: ((CLLocation?, String?) -> Void)?

    public override init() {
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyBest
    }

    @objc public func requestPermission() {
        manager.requestWhenInUseAuthorization()
    }

    @objc public func getCurrentLocation(
        completion: @escaping (Double, Double, String?) -> Void
    ) {
        let status = manager.authorizationStatus
        if status == .denied || status == .restricted {
            completion(0, 0, "Permissão de localização negada")
            return
        }

        let previousCallback = locationCallback
        locationCallback = { location, error in
            if let error = error {
                completion(0, 0, error)
            } else if let location = location {
                completion(location.coordinate.latitude, location.coordinate.longitude, nil)
            } else {
                completion(0, 0, "Localização indisponível")
            }
        }
        previousCallback?(nil, "Solicitação de localização substituída")

        if status == .notDetermined {
            manager.requestWhenInUseAuthorization()
        } else {
            manager.requestLocation()
        }
    }

    @objc public func calculateDistance(
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double
    ) -> Double {
        let from = CLLocation(latitude: fromLat, longitude: fromLng)
        let to = CLLocation(latitude: toLat, longitude: toLng)
        return from.distance(from: to)
    }

    // MARK: - CLLocationManagerDelegate

    public func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let location = locations.last else { return }
        let callback = locationCallback
        locationCallback = nil
        callback?(location, nil)
    }

    public func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        let callback = locationCallback
        locationCallback = nil
        callback?(nil, error.localizedDescription)
    }

    public func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        switch manager.authorizationStatus {
        case .authorizedWhenInUse, .authorizedAlways:
            if locationCallback != nil {
                manager.requestLocation()
            }
        case .denied, .restricted:
            let callback = locationCallback
            locationCallback = nil
            callback?(nil, "Permissão de localização negada")
        case .notDetermined:
            break
        @unknown default:
            break
        }
    }
}
