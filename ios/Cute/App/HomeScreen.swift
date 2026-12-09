import SwiftUI

struct HomeScreen: View {
    let game: LocalGame
    let online: OnlineAccess

    var body: some View {
        List {
            Section {
                VStack(alignment: .leading) {
                    Text("Cute").font(.largeTitle).accessibilityAddTraits(.isHeader)
                    Text("Chess Up To Eleven").font(.subheadline)
                }
            }
            Section {
                NavigationLink {
                    BoardScreen(game: game)
                } label: {
                    VStack(alignment: .leading) {
                        Text("Pass-and-play")
                        Text("Two players on one phone. Play a match to 15 points.")
                            .font(.subheadline)
                    }
                }
                NavigationLink {
                    OnlineEntryScreen(access: online)
                } label: {
                    VStack(alignment: .leading) {
                        Text("Online play")
                        Text("Two players on separate phones using the same Wi-Fi.")
                            .font(.subheadline)
                    }
                }
            }
        }
    }
}
