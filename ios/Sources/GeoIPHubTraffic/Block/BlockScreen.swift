import UIKit

final class BlockViewController: UIViewController {
    private let titleText: String
    private let messageText: String
    private let reference: String?

    init(title: String, message: String, reference: String?) {
        titleText = title
        messageText = message
        self.reference = reference
        super.init(nibName: nil, bundle: nil)
        isModalInPresentation = true
    }

    required init?(coder: NSCoder) { nil }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground
        view.accessibilityViewIsModal = true

        let title = UILabel()
        title.text = titleText
        title.font = UIFont.preferredFont(forTextStyle: .title2).withWeight(.semibold)
        title.adjustsFontForContentSizeCategory = true
        title.textColor = .label
        title.textAlignment = .center
        title.numberOfLines = 0
        title.accessibilityTraits = .header

        let message = UILabel()
        message.text = messageText
        message.font = UIFont.preferredFont(forTextStyle: .body)
        message.adjustsFontForContentSizeCategory = true
        message.textColor = .secondaryLabel
        message.textAlignment = .center
        message.numberOfLines = 0

        let stack = UIStackView(arrangedSubviews: [title, message])
        stack.axis = .vertical
        stack.alignment = .fill
        stack.spacing = 8

        if let reference {
            let ref = UILabel()
            ref.text = "Reference: " + reference
            ref.font = UIFont.monospacedSystemFont(ofSize: UIFont.preferredFont(forTextStyle: .footnote).pointSize, weight: .regular)
            ref.textColor = .tertiaryLabel
            ref.textAlignment = .center
            stack.setCustomSpacing(24, after: message)
            stack.addArrangedSubview(ref)
        }

        stack.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(stack)
        let g = view.readableContentGuide
        NSLayoutConstraint.activate([
            stack.leadingAnchor.constraint(equalTo: g.leadingAnchor, constant: 16),
            stack.trailingAnchor.constraint(equalTo: g.trailingAnchor, constant: -16),
            stack.centerYAnchor.constraint(equalTo: view.safeAreaLayoutGuide.centerYAnchor),
            stack.widthAnchor.constraint(lessThanOrEqualToConstant: 480),
        ])
    }
}

private extension UIFont {
    func withWeight(_ w: UIFont.Weight) -> UIFont {
        let d = fontDescriptor.addingAttributes([.traits: [UIFontDescriptor.TraitKey.weight: w]])
        return UIFont(descriptor: d, size: 0)
    }
}

@MainActor
final class BlockScreen {
    private var windows: [UIWindow] = []
    private var pending: (String, String, String?)?
    private var token: NSObjectProtocol?

    nonisolated init() {}

    func show(title: String, message: String, reference: String?) {
        pending = (title, message, reference)
        present()
        if token == nil {
            token = NotificationCenter.default.addObserver(forName: UIScene.didActivateNotification, object: nil, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.present() }
            }
        }
    }

    func hide() {
        pending = nil
        if let t = token { NotificationCenter.default.removeObserver(t) }
        token = nil
        for w in windows {
            w.isHidden = true
            w.rootViewController = nil
        }
        windows = []
    }

    var isShown: Bool { pending != nil }

    private func present() {
        guard let p = pending else { return }
        for case let scene as UIWindowScene in UIApplication.shared.connectedScenes {
            guard scene.activationState == .foregroundActive || scene.activationState == .foregroundInactive else { continue }
            if windows.contains(where: { $0.windowScene === scene }) { continue }
            let w = UIWindow(windowScene: scene)
            w.windowLevel = .alert + 1
            w.rootViewController = BlockViewController(title: p.0, message: p.1, reference: p.2)
            w.isHidden = false
            w.makeKeyAndVisible()
            windows.append(w)
        }
    }
}
