import SwiftUI
import UIKit

@available(iOS 26.0, *)
struct NuvioSegmentedTabBarItem {
    let title: String
    let baseImage: UIImage
    let accentImage: UIImage
    let tintsBaseImage: Bool
    let tintsAccentImage: Bool
}

/// The glass tab bar: a pill with the tabs and a circle of its own for one detached destination.
/// Collapsing folds the pill into a circle around its current tab in one corner and leaves the
/// detached circle in the other.
@available(iOS 26.0, *)
struct NuvioSegmentedTabBar: UIViewRepresentable {
    static let barHeight: CGFloat = 62
    static let compactBarHeight: CGFloat = 44

    static func height(compact: Bool) -> CGFloat {
        compact ? compactBarHeight : barHeight
    }

    let items: [NuvioSegmentedTabBarItem]
    let detachedItem: NuvioSegmentedTabBarItem
    let contentKey: String
    /// `UISegmentedControl.noSegment` while the current destination is not in the pill.
    let selectedIndex: Int
    let isDetachedSelected: Bool
    let isExpanded: Bool
    let isCompact: Bool
    let accentColor: UIColor
    let indicatorColor: UIColor
    let hapticsEnabled: () -> Bool
    let onSelect: (Int) -> Void
    let onReselect: (Int) -> Void
    let onDetachedTap: () -> Void
    let onCollapsedTap: () -> Void

    func makeUIView(context: Context) -> NuvioSegmentedTabBarView {
        let view = NuvioSegmentedTabBarView()
        apply(to: view)
        return view
    }

    func updateUIView(_ view: NuvioSegmentedTabBarView, context: Context) {
        apply(to: view)
    }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView: NuvioSegmentedTabBarView, context: Context) -> CGSize? {
        CGSize(width: proposal.width ?? 360, height: Self.height(compact: isCompact))
    }

    private func apply(to view: NuvioSegmentedTabBarView) {
        let control = view.segmentedControl
        control.hapticsEnabled = hapticsEnabled
        control.onSelect = onSelect
        control.onReselect = onReselect
        control.activeTintColor = accentColor
        control.indicatorColor = indicatorColor
        view.setCompact(isCompact)
        if view.appliedContentKey != contentKey {
            view.appliedContentKey = contentKey
            control.setItems(items, horizontal: isCompact)
        }
        if !control.isTrackingTouch, control.selectedSegmentIndex != selectedIndex {
            control.select(selectedIndex)
        }
        view.onDetachedTap = onDetachedTap
        view.onCollapsedTap = onCollapsedTap
        view.setDetachedItem(detachedItem, tint: accentColor)
        view.setDetachedSelected(isDetachedSelected)
        view.setCollapsedItem(from: items, selectedIndex: selectedIndex, tint: accentColor)
        view.setExpanded(isExpanded)
    }
}

@available(iOS 26.0, *)
final class NuvioSegmentedTabBarView: UIView {
    /// Diameter of both circles while collapsed.
    private var collapsedSize: CGFloat { isCompact ? 40 : 48 }
    private static let expandedInset: CGFloat = 4
    private static let detachedGap: CGFloat = 8
    private static let selectionInset: CGFloat = 3

    let segmentedControl = NuvioTabSegmentedControl(items: nil)
    var appliedContentKey: String?
    var onCollapsedTap: () -> Void = {}
    var onDetachedTap: () -> Void = {}

    /// Renders both pieces of glass together, so they sample the content as one surface.
    private let glassContainer: UIVisualEffectView
    private let glassView: UIVisualEffectView
    private let detachedGlass: UIVisualEffectView
    private let detachedSelection = UIView()
    private let detachedBaseIcon = UIImageView()
    private let detachedAccentIcon = UIImageView()
    private let collapsedSelection = UIView()
    private let collapsedIcon = UIImageView()
    private var isExpanded = true
    private var isCompact = false
    private var isDetachedSelected = false
    /// The tab the pill folds around: the last one selected in it, also while the detached item or a
    /// destination outside the bar is current.
    private var collapsedIndex = 0
    private var collapsedItemCount = 0
    private var isCollapsedItemSelected = false
    private var hasLaidOut = false
    private var detachedTrailingConstraint: NSLayoutConstraint!
    private var detachedSizeConstraint: NSLayoutConstraint!
    private var leadingConstraint: NSLayoutConstraint!
    private var widthConstraint: NSLayoutConstraint!
    private var heightConstraint: NSLayoutConstraint!
    private var controlWidthConstraint: NSLayoutConstraint!
    private var controlHeightConstraint: NSLayoutConstraint!
    private var collapsedCenterXConstraint: NSLayoutConstraint!
    private var collapsedCenterYConstraint: NSLayoutConstraint!
    private var collapsedSelectionSizeConstraint: NSLayoutConstraint!
    private lazy var collapsedTap = UITapGestureRecognizer(target: self, action: #selector(handleCollapsedTap))
    private lazy var detachedTap = UITapGestureRecognizer(target: self, action: #selector(handleDetachedTap))

    override init(frame: CGRect) {
        let glass = UIGlassEffect()
        glass.isInteractive = true
        glassView = UIVisualEffectView(effect: glass)
        let detached = UIGlassEffect()
        detached.isInteractive = true
        detachedGlass = UIVisualEffectView(effect: detached)
        // Below the resting gap, so the pieces only reach for each other if the spring brings them close.
        let container = UIGlassContainerEffect()
        container.spacing = 6
        glassContainer = UIVisualEffectView(effect: container)
        super.init(frame: frame)
        backgroundColor = .clear

        addSubview(glassContainer)
        glassContainer.translatesAutoresizingMaskIntoConstraints = false
        glassContainer.contentView.addSubview(detachedGlass)
        detachedGlass.translatesAutoresizingMaskIntoConstraints = false
        glassContainer.contentView.addSubview(glassView)
        glassView.translatesAutoresizingMaskIntoConstraints = false
        glassView.contentView.clipsToBounds = true
        glassView.contentView.addSubview(segmentedControl)
        segmentedControl.translatesAutoresizingMaskIntoConstraints = false
        glassView.contentView.addSubview(collapsedSelection)
        collapsedSelection.translatesAutoresizingMaskIntoConstraints = false
        Self.styleSelection(collapsedSelection)
        glassView.contentView.addSubview(collapsedIcon)
        collapsedIcon.translatesAutoresizingMaskIntoConstraints = false
        collapsedIcon.contentMode = .scaleAspectFit
        collapsedIcon.alpha = 0
        Self.addLegibilityShadow(to: collapsedIcon)
        glassView.accessibilityTraits = .button
        setUpDetachedContent()

        let bar = glassContainer.contentView
        detachedTrailingConstraint = detachedGlass.trailingAnchor.constraint(
            equalTo: bar.trailingAnchor,
            constant: -Self.expandedInset
        )
        detachedSizeConstraint = detachedGlass.heightAnchor.constraint(equalToConstant: NuvioSegmentedTabBar.barHeight)
        leadingConstraint = glassView.leadingAnchor.constraint(equalTo: bar.leadingAnchor, constant: Self.expandedInset)
        widthConstraint = glassView.widthAnchor.constraint(equalToConstant: 300)
        heightConstraint = glassView.heightAnchor.constraint(equalToConstant: NuvioSegmentedTabBar.barHeight)
        controlWidthConstraint = segmentedControl.widthAnchor.constraint(equalToConstant: 296)
        controlHeightConstraint = segmentedControl.heightAnchor.constraint(equalToConstant: NuvioSegmentedTabBar.barHeight - 5)
        // From the leading edge, which stays put while the pill closes from the other side.
        collapsedCenterXConstraint = collapsedIcon.centerXAnchor.constraint(
            equalTo: glassView.contentView.leadingAnchor,
            constant: collapsedSize / 2
        )
        collapsedCenterYConstraint = collapsedIcon.centerYAnchor.constraint(equalTo: glassView.contentView.centerYAnchor)
        collapsedSelectionSizeConstraint = collapsedSelection.heightAnchor.constraint(
            equalToConstant: collapsedSize - Self.selectionInset * 2
        )

        let padding: CGFloat = 2
        NSLayoutConstraint.activate([
            leadingConstraint,
            widthConstraint,
            heightConstraint,
            glassContainer.leadingAnchor.constraint(equalTo: leadingAnchor),
            glassContainer.trailingAnchor.constraint(equalTo: trailingAnchor),
            glassContainer.topAnchor.constraint(equalTo: topAnchor),
            glassContainer.bottomAnchor.constraint(equalTo: bottomAnchor),
            detachedTrailingConstraint,
            detachedSizeConstraint,
            detachedGlass.widthAnchor.constraint(equalTo: detachedGlass.heightAnchor),
            detachedGlass.bottomAnchor.constraint(equalTo: bar.bottomAnchor),
            glassView.bottomAnchor.constraint(equalTo: bar.bottomAnchor),
            segmentedControl.leadingAnchor.constraint(equalTo: glassView.contentView.leadingAnchor, constant: padding),
            controlWidthConstraint,
            segmentedControl.topAnchor.constraint(equalTo: glassView.contentView.topAnchor, constant: padding),
            controlHeightConstraint,
            collapsedCenterXConstraint,
            collapsedCenterYConstraint,
            collapsedSelectionSizeConstraint,
            collapsedSelection.widthAnchor.constraint(equalTo: collapsedSelection.heightAnchor),
            collapsedSelection.centerXAnchor.constraint(equalTo: collapsedIcon.centerXAnchor),
            collapsedSelection.centerYAnchor.constraint(equalTo: glassView.contentView.centerYAnchor),
            collapsedIcon.widthAnchor.constraint(equalToConstant: 24),
            collapsedIcon.heightAnchor.constraint(equalToConstant: 24),
        ])

        glassView.addGestureRecognizer(collapsedTap)
        collapsedTap.isEnabled = false
        detachedGlass.addGestureRecognizer(detachedTap)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    /// The circular counterpart of the segmented control's selection.
    private static func styleSelection(_ view: UIView) {
        view.backgroundColor = UIColor.black.withAlphaComponent(0.34)
        view.layer.borderColor = UIColor.white.withAlphaComponent(0.28).cgColor
        view.layer.borderWidth = 1
        view.isUserInteractionEnabled = false
        view.alpha = 0
    }

    private static func addLegibilityShadow(to view: UIView) {
        view.layer.shadowColor = UIColor.black.cgColor
        view.layer.shadowRadius = 2
        view.layer.shadowOffset = .zero
        view.layer.shadowOpacity = 0.35
    }

    private func setUpDetachedContent() {
        let content = detachedGlass.contentView
        Self.styleSelection(detachedSelection)
        detachedBaseIcon.tintColor = .white
        Self.addLegibilityShadow(to: detachedBaseIcon)
        detachedAccentIcon.alpha = 0

        content.addSubview(detachedSelection)
        detachedSelection.translatesAutoresizingMaskIntoConstraints = false
        NSLayoutConstraint.activate([
            detachedSelection.leadingAnchor.constraint(equalTo: content.leadingAnchor, constant: Self.selectionInset),
            detachedSelection.trailingAnchor.constraint(equalTo: content.trailingAnchor, constant: -Self.selectionInset),
            detachedSelection.topAnchor.constraint(equalTo: content.topAnchor, constant: Self.selectionInset),
            detachedSelection.bottomAnchor.constraint(equalTo: content.bottomAnchor, constant: -Self.selectionInset),
        ])
        for icon in [detachedBaseIcon, detachedAccentIcon] {
            icon.contentMode = .scaleAspectFit
            content.addSubview(icon)
            icon.translatesAutoresizingMaskIntoConstraints = false
            NSLayoutConstraint.activate([
                icon.centerXAnchor.constraint(equalTo: content.centerXAnchor),
                icon.centerYAnchor.constraint(equalTo: content.centerYAnchor),
                icon.widthAnchor.constraint(equalToConstant: 24),
                icon.heightAnchor.constraint(equalToConstant: 24),
            ])
        }
        detachedGlass.isAccessibilityElement = true
        detachedGlass.accessibilityTraits = .button
    }

    func setDetachedItem(_ item: NuvioSegmentedTabBarItem, tint: UIColor) {
        detachedBaseIcon.image = item.baseImage.withRenderingMode(item.tintsBaseImage ? .alwaysTemplate : .alwaysOriginal)
        detachedAccentIcon.image = item.accentImage
            .withRenderingMode(item.tintsAccentImage ? .alwaysTemplate : .alwaysOriginal)
        detachedAccentIcon.tintColor = tint
        detachedGlass.accessibilityLabel = item.title
    }

    func setDetachedSelected(_ selected: Bool) {
        guard selected != isDetachedSelected else { return }
        isDetachedSelected = selected
        detachedGlass.accessibilityTraits = selected ? [.button, .selected] : .button
        guard hasLaidOut, window != nil else {
            applyDetachedContent()
            return
        }
        if selected {
            detachedSelection.transform = CGAffineTransform(scaleX: 0.6, y: 0.6)
        }
        Self.animateSpring(duration: 0.4) { self.applyDetachedContent() }
    }

    private func applyDetachedContent() {
        detachedSelection.alpha = isDetachedSelected ? 1 : 0
        detachedSelection.transform = isDetachedSelected ? .identity : CGAffineTransform(scaleX: 0.6, y: 0.6)
        detachedAccentIcon.alpha = isDetachedSelected ? 1 : 0
        detachedBaseIcon.alpha = isDetachedSelected ? 0 : 1
    }

    private static func animateSpring(duration: TimeInterval, _ animations: @escaping () -> Void) {
        UIView.animate(
            springDuration: duration,
            bounce: 0.18,
            initialSpringVelocity: 0,
            delay: 0,
            options: [.beginFromCurrentState, .allowUserInteraction],
            animations: animations
        )
    }

    func setCollapsedItem(from items: [NuvioSegmentedTabBarItem], selectedIndex: Int, tint: UIColor) {
        guard !items.isEmpty else { return }
        let selected = items.indices.contains(selectedIndex)
        if selected {
            collapsedIndex = selectedIndex
        } else if items.count != collapsedItemCount {
            collapsedIndex = 0
        }
        collapsedItemCount = items.count
        let item = items[collapsedIndex]
        let image = selected ? item.accentImage : item.baseImage
        let tinted = selected ? item.tintsAccentImage : item.tintsBaseImage
        collapsedIcon.image = image.withRenderingMode(tinted ? .alwaysTemplate : .alwaysOriginal)
        collapsedIcon.tintColor = selected ? tint : .white
        collapsedIcon.layer.shadowOpacity = selected ? 0 : 0.35
        glassView.accessibilityLabel = item.title
        isCollapsedItemSelected = selected
        collapsedSelection.alpha = !isExpanded && selected ? 1 : 0
        placeCollapsedIcon()
    }

    func setCompact(_ compact: Bool) {
        guard compact != isCompact else { return }
        isCompact = compact
        applyState()
    }

    /// Where the two pieces rest while the pill is open.
    private var expandedFrame: (leading: CGFloat, width: CGFloat, detachedTrailing: CGFloat) {
        let circle = NuvioSegmentedTabBar.height(compact: isCompact)
        let available = max(
            bounds.width - Self.expandedInset * 2 - Self.detachedGap - circle,
            collapsedSize
        )
        guard isCompact else {
            return (Self.expandedInset, available, Self.expandedInset)
        }
        let width = min(available, max(segmentedControl.preferredCompactWidth, collapsedSize))
        let leading = (bounds.width - width - Self.detachedGap - circle) / 2
        return (leading, width, leading)
    }

    func setExpanded(_ expanded: Bool) {
        guard expanded != isExpanded else { return }
        isExpanded = expanded
        guard hasLaidOut, window != nil else {
            applyState()
            return
        }
        layoutIfNeeded()
        // The labels clear out ahead of the closing edge, and come back behind the opening one.
        UIView.animate(
            withDuration: expanded ? 0.28 : 0.18,
            delay: expanded ? 0.1 : 0,
            options: [.beginFromCurrentState, .allowUserInteraction, .curveEaseInOut]
        ) {
            self.segmentedControl.alpha = expanded ? 1 : 0
        }
        Self.animateSpring(duration: 0.5) {
            self.applyLayoutState()
            self.layoutIfNeeded()
        }
    }

    private func applyState() {
        segmentedControl.alpha = isExpanded ? 1 : 0
        applyLayoutState()
    }

    private func applyLayoutState() {
        let expanded = expandedFrame
        let barHeight = NuvioSegmentedTabBar.height(compact: isCompact)
        leadingConstraint.constant = isExpanded ? expanded.leading : 0
        widthConstraint.constant = isExpanded ? expanded.width : collapsedSize
        heightConstraint.constant = isExpanded ? barHeight : collapsedSize
        detachedTrailingConstraint.constant = isExpanded ? -expanded.detachedTrailing : 0
        detachedSizeConstraint.constant = isExpanded ? barHeight : collapsedSize
        controlWidthConstraint.constant = expanded.width - 4
        controlHeightConstraint.constant = barHeight - 5
        placeCollapsedIcon()
        collapsedSelectionSizeConstraint.constant = collapsedSize - Self.selectionInset * 2
        collapsedSelection.layer.cornerRadius = collapsedSelectionSizeConstraint.constant / 2
        collapsedSelection.alpha = !isExpanded && isCollapsedItemSelected ? 1 : 0
        collapsedIcon.alpha = isExpanded ? 0 : 1
        segmentedControl.isUserInteractionEnabled = isExpanded
        collapsedTap.isEnabled = !isExpanded
        detachedSelection.layer.cornerRadius = detachedSizeConstraint.constant / 2 - Self.selectionInset
        glassView.isAccessibilityElement = !isExpanded
        applyDetachedContent()
    }

    /// Open, the collapsed icon lies over the one in its tab, so it reads as a single icon that
    /// travels between the tab and the circle.
    private func placeCollapsedIcon() {
        let tabIcon = segmentedControl.iconOffset(at: collapsedIndex, controlWidth: expandedFrame.width - 4)
        collapsedCenterXConstraint.constant = isExpanded ? 2 + tabIcon.x : collapsedSize / 2
        collapsedCenterYConstraint.constant = isExpanded ? tabIcon.y : 0
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        glassView.cornerConfiguration = .capsule()
        detachedGlass.cornerConfiguration = .capsule()
        let expanded = expandedFrame
        if !hasLaidOut
            || (isExpanded && (widthConstraint.constant != expanded.width || leadingConstraint.constant != expanded.leading))
            || controlWidthConstraint.constant != expanded.width - 4 {
            hasLaidOut = bounds.width > 0
            applyState()
        }
    }

    override func point(inside point: CGPoint, with event: UIEvent?) -> Bool {
        glassView.frame.contains(point) || detachedGlass.frame.contains(point)
    }

    @objc private func handleCollapsedTap() {
        onCollapsedTap()
    }

    @objc private func handleDetachedTap() {
        onDetachedTap()
    }
}

@available(iOS 26.0, *)
final class NuvioTabSegmentedControl: UISegmentedControl {
    var hapticsEnabled: () -> Bool = { true }
    var onSelect: (Int) -> Void = { _ in }
    var onReselect: (Int) -> Void = { _ in }

    var activeTintColor: UIColor = .tintColor {
        didSet {
            guard activeTintColor != oldValue else { return }
            accentViews.forEach { $0.tintColor = activeTintColor }
        }
    }

    var indicatorColor: UIColor = .tintColor {
        didSet {
            guard indicatorColor != oldValue else { return }
            applySelectionTint()
        }
    }

    private func applySelectionTint() {
        selectedSegmentTintColor = UIColor.black.withAlphaComponent(0.34)
    }

    private let selectionBorder: CAShapeLayer = {
        let border = CAShapeLayer()
        border.fillColor = UIColor.clear.cgColor
        border.strokeColor = UIColor.white.withAlphaComponent(0.28).cgColor
        border.lineWidth = 1
        border.zPosition = 10
        return border
    }()

    private(set) var isTrackingTouch = false

    private static let baseViewTag = 8_801
    private static let accentViewTag = 8_802
    private var baseViews: [NuvioTabItemContentView] = []
    private var accentViews: [NuvioTabItemContentView] = []
    private var originalIndex: Int?
    private weak var cachedLensView: UIView?
    private var displayLink: CADisplayLink?
    private var displayLinkProxy: NuvioDisplayLinkProxy?
    private var lastLensRect: CGRect = .zero
    private var stableFrames = 0

    private let feedback: UIImpactFeedbackGenerator = {
        let generator = UIImpactFeedbackGenerator(style: .light)
        generator.prepare()
        return generator
    }()

    override init(items: [Any]?) {
        super.init(items: items)
        accessibilityTraits = .tabBar
        applySelectionTint()
        layer.addSublayer(selectionBorder)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    var preferredCompactWidth: CGFloat {
        let widest = baseViews.map(\.intrinsicContentSize.width).max() ?? 60
        return CGFloat(numberOfSegments) * (widest + 24) + 4
    }

    /// Centre of a segment's icon: from the leading edge, and from the vertical centre.
    func iconOffset(at index: Int, controlWidth: CGFloat) -> CGPoint {
        guard numberOfSegments > 0, baseViews.indices.contains(index) else { return .zero }
        let segmentCenter = controlWidth / CGFloat(numberOfSegments) * (CGFloat(index) + 0.5)
        let offset = baseViews[index].iconOffset
        return CGPoint(x: segmentCenter + offset.x, y: offset.y)
    }

    /// Selects a segment, or none, from outside the control.
    func select(_ index: Int) {
        selectedSegmentIndex = index
        wakeDisplayLink()
    }

    func setItems(_ items: [NuvioSegmentedTabBarItem], horizontal: Bool) {
        let keepIndex = selectedSegmentIndex
        if numberOfSegments != items.count {
            removeAllSegments()
            for (index, item) in items.enumerated() {
                insertSegment(withTitle: item.title, at: index, animated: false)
            }
        } else {
            for (index, item) in items.enumerated() {
                setTitle(item.title, forSegmentAt: index)
            }
        }
        if keepIndex >= 0, keepIndex < numberOfSegments {
            selectedSegmentIndex = keepIndex
        }

        for segment in segmentViews() {
            segment.viewWithTag(Self.baseViewTag)?.removeFromSuperview()
            segment.viewWithTag(Self.accentViewTag)?.removeFromSuperview()
        }
        cachedLensView = nil
        baseViews = items.map {
            let view = NuvioTabItemContentView(title: $0.title, image: $0.baseImage, tintsImage: $0.tintsBaseImage, horizontal: horizontal)
            view.tintColor = .white
            view.drawsLegibilityShadow = true
            return view
        }
        accentViews = items.map {
            let view = NuvioTabItemContentView(title: $0.title, image: $0.accentImage, tintsImage: $0.tintsAccentImage, horizontal: horizontal)
            view.tintColor = activeTintColor
            return view
        }
        setNeedsLayout()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        for subview in subviews where subview is UIImageView {
            subview.alpha = 0
        }
        hideLabels(in: self)
        injectItemViews()
        wakeDisplayLink()
    }

    override func didAddSubview(_ subview: UIView) {
        super.didAddSubview(subview)
        hideLabels(in: subview)
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        if window != nil {
            startDisplayLink()
        } else {
            displayLink?.invalidate()
            displayLink = nil
            displayLinkProxy = nil
        }
    }

    // MARK: Segment content

    private func segmentViews() -> [UIView] {
        var found: [UIView] = []
        func search(_ view: UIView) {
            for subview in view.subviews {
                if String(describing: type(of: subview)) == "UISegment" {
                    found.append(subview)
                } else {
                    search(subview)
                }
            }
        }
        search(self)
        return found.sorted { $0.frame.minX < $1.frame.minX }
    }

    private func hideLabels(in view: UIView) {
        if let label = view as? UILabel,
           label.superview?.tag != Self.baseViewTag,
           label.superview?.tag != Self.accentViewTag {
            label.isHidden = true
        }
        view.subviews.forEach(hideLabels(in:))
    }

    private func injectItemViews() {
        let segments = segmentViews()
        guard segments.count == baseViews.count, segments.count == accentViews.count else { return }
        for (index, segment) in segments.enumerated() {
            if segment.viewWithTag(Self.baseViewTag) == nil {
                attach(baseViews[index], tag: Self.baseViewTag, to: segment)
            }
            if segment.viewWithTag(Self.accentViewTag) == nil {
                let accent = accentViews[index]
                attach(accent, tag: Self.accentViewTag, to: segment)
                let mask = CAShapeLayer()
                mask.path = UIBezierPath(rect: .zero).cgPath
                accent.layer.mask = mask
            }
        }
    }

    private func attach(_ view: NuvioTabItemContentView, tag: Int, to segment: UIView) {
        view.tag = tag
        view.translatesAutoresizingMaskIntoConstraints = false
        segment.addSubview(view)
        let size = view.intrinsicContentSize
        NSLayoutConstraint.activate([
            view.centerXAnchor.constraint(equalTo: segment.centerXAnchor),
            view.centerYAnchor.constraint(equalTo: segment.centerYAnchor),
            view.widthAnchor.constraint(equalToConstant: size.width),
            view.heightAnchor.constraint(equalToConstant: size.height),
        ])
    }

    // MARK: Accent masking to the lens

    private func startDisplayLink() {
        guard displayLink == nil else { return }
        let proxy = NuvioDisplayLinkProxy(control: self)
        displayLinkProxy = proxy
        let link = CADisplayLink(target: proxy, selector: #selector(NuvioDisplayLinkProxy.tick))
        link.add(to: .main, forMode: .common)
        displayLink = link
    }

    private func wakeDisplayLink() {
        displayLink?.isPaused = false
        stableFrames = 0
    }

    private func lensRect() -> CGRect {
        guard selectedSegmentIndex >= 0 else { return .zero }
        // The control may drop its lens while nothing is selected and make a new one later.
        if cachedLensView?.window == nil {
            cachedLensView = findLensView()
        }
        let selfLayer = layer.presentation() ?? layer
        if let lens = cachedLensView {
            let lensLayer = lens.layer.presentation() ?? lens.layer
            return selfLayer.convert(lensLayer.bounds, from: lensLayer)
        }
        let segments = segmentViews()
        guard selectedSegmentIndex >= 0, selectedSegmentIndex < segments.count else { return .zero }
        return segments[selectedSegmentIndex].frame
    }

    private func findLensView() -> UIView? {
        func search(_ view: UIView) -> UIView? {
            for subview in view.subviews {
                if String(describing: type(of: subview)) == "_UILiquidLensView" { return subview }
                if let found = search(subview) { return found }
            }
            return nil
        }
        if let lens = search(self) { return lens }
        guard let container = segmentViews().first?.superview, let wrapper = container.superview else { return nil }
        return wrapper.subviews.first { $0 !== container && !$0.subviews.isEmpty }
    }

    fileprivate func updateAccentMasks() {
        let rect = lensRect()
        if rect == lastLensRect {
            stableFrames += 1
            if stableFrames >= 3 {
                displayLink?.isPaused = true
                return
            }
        } else {
            stableFrames = 0
            lastLensRect = rect
        }

        CATransaction.begin()
        CATransaction.setDisableActions(true)
        if rect.isEmpty {
            selectionBorder.path = nil
        } else {
            let edge = rect.insetBy(dx: 0.5, dy: 0.5)
            selectionBorder.path = UIBezierPath(roundedRect: edge, cornerRadius: edge.height / 2).cgPath
        }
        let selfLayer = layer.presentation() ?? layer
        for (base, accent) in zip(baseViews, accentViews) {
            let accentLayer = accent.layer.presentation() ?? accent.layer
            let frameInControl = selfLayer.convert(accentLayer.bounds, from: accentLayer)
            let local = rect.offsetBy(dx: -frameInControl.minX, dy: -frameInControl.minY)
            let capsule = UIBezierPath(roundedRect: local, cornerRadius: rect.height / 2)

            let accentMask = (accent.layer.mask as? CAShapeLayer) ?? CAShapeLayer()
            accentMask.path = capsule.cgPath
            accent.layer.mask = accentMask

            if rect.intersects(frameInControl) {
                let baseMask = (base.layer.mask as? CAShapeLayer) ?? CAShapeLayer()
                let path = UIBezierPath(rect: base.bounds)
                path.append(capsule)
                baseMask.fillRule = .evenOdd
                baseMask.path = path.cgPath
                base.layer.mask = baseMask
            } else {
                base.layer.mask = nil
            }
        }
        CATransaction.commit()
    }

    // MARK: Touch handling

    private func segmentIndex(at point: CGPoint) -> Int {
        guard numberOfSegments > 0 else { return 0 }
        let width = bounds.width / CGFloat(numberOfSegments)
        return min(max(Int(point.x / width), 0), numberOfSegments - 1)
    }

    private var movesLensOnTouchDown: Bool {
        !traitCollection.preferredContentSizeCategory.isAccessibilityCategory
    }

    private func tick() {
        guard hapticsEnabled() else { return }
        feedback.impactOccurred()
        feedback.prepare()
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
        isTrackingTouch = true
        wakeDisplayLink()
        if let touch = touches.first, movesLensOnTouchDown {
            originalIndex = selectedSegmentIndex
            selectedSegmentIndex = segmentIndex(at: touch.location(in: self))
            tick()
        }
        super.touchesBegan(touches, with: event)
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
        wakeDisplayLink()
        if let touch = touches.first, movesLensOnTouchDown {
            let index = segmentIndex(at: touch.location(in: self))
            if index != selectedSegmentIndex {
                selectedSegmentIndex = index
                tick()
            }
        }
        super.touchesMoved(touches, with: event)
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
        wakeDisplayLink()
        if movesLensOnTouchDown, let originalIndex {
            if selectedSegmentIndex != originalIndex {
                onSelect(selectedSegmentIndex)
            } else {
                onReselect(selectedSegmentIndex)
            }
        }
        originalIndex = nil
        isTrackingTouch = false
        super.touchesEnded(touches, with: event)
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) {
        wakeDisplayLink()
        if movesLensOnTouchDown, let originalIndex {
            selectedSegmentIndex = originalIndex
        }
        originalIndex = nil
        isTrackingTouch = false
        super.touchesCancelled(touches, with: event)
    }
}

@available(iOS 26.0, *)
@MainActor
private final class NuvioDisplayLinkProxy: NSObject {
    weak var control: NuvioTabSegmentedControl?

    init(control: NuvioTabSegmentedControl) {
        self.control = control
    }

    @objc func tick(_ link: CADisplayLink) {
        guard let control else {
            link.invalidate()
            return
        }
        control.updateAccentMasks()
    }
}

@available(iOS 26.0, *)
final class NuvioTabItemContentView: UIView {
    private let title: String
    private let image: UIImage
    private let tintsImage: Bool
    private let horizontal: Bool
    var drawsLegibilityShadow = false

    private static let iconSize: CGFloat = 24
    private static let iconArea: CGFloat = 28
    private let font = UIFont.systemFont(ofSize: 11, weight: .medium)

    init(title: String, image: UIImage, tintsImage: Bool, horizontal: Bool = false) {
        self.title = title
        self.image = image
        self.tintsImage = tintsImage
        self.horizontal = horizontal
        super.init(frame: .zero)
        isOpaque = false
        isUserInteractionEnabled = false
        contentMode = .redraw
    }

    required init?(coder: NSCoder) {
        title = ""
        image = UIImage()
        tintsImage = true
        horizontal = false
        super.init(coder: coder)
        isHidden = true
    }

    override func tintColorDidChange() {
        super.tintColorDidChange()
        setNeedsDisplay()
    }

    private static let horizontalGap: CGFloat = 6

    override var intrinsicContentSize: CGSize {
        let text = (title as NSString).size(withAttributes: [.font: font])
        if horizontal {
            return CGSize(
                width: Self.iconSize + Self.horizontalGap + ceil(text.width) + 4,
                height: max(Self.iconSize, ceil(text.height)) + 4
            )
        }
        return CGSize(width: ceil(max(Self.iconSize, text.width)) + 4, height: Self.iconArea + ceil(text.height))
    }

    /// Where the icon is drawn, relative to the centre of the view.
    var iconOffset: CGPoint {
        let size = intrinsicContentSize
        return horizontal
            ? CGPoint(x: (Self.iconSize + 4 - size.width) / 2, y: 0)
            : CGPoint(x: 0, y: Self.iconArea / 2 - 1 - size.height / 2)
    }

    override func draw(_ rect: CGRect) {
        guard let context = UIGraphicsGetCurrentContext() else { return }
        let color = tintColor ?? .white
        if drawsLegibilityShadow {
            context.setShadow(offset: .zero, blur: 3, color: UIColor.black.withAlphaComponent(0.35).cgColor)
        }

        let aspect = image.size.height > 0 ? image.size.width / image.size.height : 1
        let iconSize = aspect >= 1
            ? CGSize(width: Self.iconSize, height: Self.iconSize / aspect)
            : CGSize(width: Self.iconSize * aspect, height: Self.iconSize)
        let attributes: [NSAttributedString.Key: Any] = [.font: font, .foregroundColor: color]
        let textSize = (title as NSString).size(withAttributes: attributes)

        let iconRect: CGRect
        let textOrigin: CGPoint
        if horizontal {
            let contentWidth = Self.iconSize + Self.horizontalGap + textSize.width
            let startX = (bounds.width - contentWidth) / 2
            iconRect = CGRect(
                x: startX + (Self.iconSize - iconSize.width) / 2,
                y: (bounds.height - iconSize.height) / 2,
                width: iconSize.width,
                height: iconSize.height
            )
            textOrigin = CGPoint(
                x: startX + Self.iconSize + Self.horizontalGap,
                y: (bounds.height - textSize.height) / 2
            )
        } else {
            iconRect = CGRect(
                x: (bounds.width - iconSize.width) / 2,
                y: (Self.iconArea - iconSize.height) / 2 - 1,
                width: iconSize.width,
                height: iconSize.height
            )
            textOrigin = CGPoint(x: (bounds.width - textSize.width) / 2, y: Self.iconArea - 1)
        }

        if tintsImage {
            color.setFill()
            image.withRenderingMode(.alwaysTemplate).withTintColor(color).draw(in: iconRect)
        } else {
            image.draw(in: iconRect)
        }
        (title as NSString).draw(at: textOrigin, withAttributes: attributes)
    }
}
