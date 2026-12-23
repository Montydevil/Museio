    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                Column {
                    if (!Platform.tv && vm.hasNow) MiniPlayer(vm)
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        val colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = acc, selectedTextColor = acc, indicatorColor = Color.Transparent,
                        )
                        NavigationBarItem(tab == 0, { tab = 0; vm.album = null; vm.playlist = null; ArtistNav.page = null; SeeAllNav.kind = null; PodcastNav.reset() }, { Icon(Icons.Filled.Home, null) }, label = { Text("Listen Now") }, colors = colors)
                        NavigationBarItem(tab == 1, { tab = 1; vm.album = null; vm.playlist = null; ArtistNav.page = null; SeeAllNav.kind = null; PodcastNav.reset() }, { Icon(Icons.Filled.Search, null) }, label = { Text("Search") }, colors = colors)
                        NavigationBarItem(tab == 2, { tab = 2; vm.album = null; vm.playlist = null; ArtistNav.page = null; SeeAllNav.kind = null; PodcastNav.reset() }, { Icon(Icons.Filled.LibraryMusic, null) }, label = { Text("Library") }, colors = colors)
                    }
                }
            },
        ) { pad ->
            Row(Modifier.padding(pad).fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    val a = vm.album
                    val pl = vm.playlist
                    val ap = ArtistNav.page
                    if (a != null) {
                        AlbumScreen(vm, a)
                    } else if (pl != null) {
                        PlaylistScreen(vm, pl)
                    } else if (ap != null) {
                        ArtistScreen(vm, ap, jelly)
                    } else if (PodcastNav.active) {
                        PodcastScreen(vm)
                    } else if (SeeAllNav.kind != null) {
                        SeeAllScreen(vm, jelly)
                    } else when (tab) {
                        0 -> HomeScreen(vm)
                        1 -> SearchScreen(vm)
                        else -> LibraryScreen(vm)
                    }
                }
                if (Platform.tv && vm.hasNow) {
                    TvSidePlayer(vm)
                }
            }
        }
        PlayerHost(vm)
    }
