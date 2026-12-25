import { useTranslation } from "react-i18next";
import { useNavigate } from "react-router-dom";
import { useState } from "react";
import "./deleteDialog.css";
import "../addDialog/addDialog.css";
import { Trans } from "react-i18next";
import { useAppStore } from "../../../store/useAppStore";
import BookUtil from "../../../utils/file/bookUtil";
import toast from "react-hot-toast";
import CoverUtil from "../../../utils/file/coverUtil";
import DatabaseService from "../../../utils/storage/databaseService";
import {
  ConfigService,
  CollectionUtil,
} from "../../../assets/lib/kookit-extra-browser.min";
import { isElectron } from "react-device-detect";
import {
  buildDeletePlan,
  removeCollectionToTrash,
  type DeletePlan,
} from "../../../utils/common";
import { dropTxtSyncState } from "../../../utils/reader/txtProgressSync";

const collectionUtil = new CollectionUtil(ConfigService);

export interface DeleteDialogProps {
  title?: string;
  name?: string;
  description?: string;
  confirmText?: string;
  successText?: string;
  handleClose?: () => void;
  handleConfirm?: () => void;
}

const DeleteDialog = (props: DeleteDialogProps) => {
  const isSearch = useAppStore((s) => s.manager.isSearch);
  const currentBook = useAppStore((s) => s.book.currentBook);
  const mode = useAppStore((s) => s.sidebar.mode);
  const shelfTitle = useAppStore((s) => s.sidebar.shelfTitle);
  const selectedBooks = useAppStore((s) => s.manager.selectedBooks);
  const isSelectBook = useAppStore((s) => s.manager.isSelectBook);
  const isDeleteAllBooksInTrash = useAppStore(
    (s) => s.book.isDeleteAllBooksInTrash
  );
  const handleFetchBooks = useAppStore((s) => s.handleFetchBooks);
  const handleSelectBook = useAppStore((s) => s.handleSelectBook);
  const handleDeleteDialog = useAppStore((s) => s.handleDeleteDialog);
  const handleFetchBookmarks = useAppStore((s) => s.handleFetchBookmarks);
  const handleSelectedBooks = useAppStore((s) => s.handleSelectedBooks);
  const handleFetchNotes = useAppStore((s) => s.handleFetchNotes);
  const handleSearch = useAppStore((s) => s.handleSearch);
  const { t } = useTranslation();
  const navigate = useNavigate();
  const isDeleteShelfBook =
    ConfigService.getReaderConfig("isDeleteShelfBook") === "yes";
  const isDisableTrashBin =
    ConfigService.getReaderConfig("isDisableTrashBin") === "yes";
  // Deleting the original file and emptying the recycle bin are authorised per
  // action: the stored preference is never treated as this session's consent.
  const [deleteOriginal, setDeleteOriginal] = useState(false);
  const [confirmClearTrash, setConfirmClearTrash] = useState(false);

  const isGeneric = Boolean(props.handleClose && props.handleConfirm);
  if (isGeneric) {
    const handleGenericCancel = () => props.handleClose?.();
    const handleGenericConfirm = () => {
      props.handleClose?.();
      props.handleConfirm?.();
      toast.success(t(props.successText || "Deletion successful"));
    };
    return (
      <div className="delete-dialog-container">
        <div className="delete-dialog-title">
          <Trans>{props.title}</Trans>
        </div>
        <div className="delete-dialog-book">
          <div className="delete-dialog-book-title">{props.name}</div>
        </div>
        <div className="delete-dialog-other-option">
          <Trans>{props.description}</Trans>
        </div>
        <div className="add-dialog-button-container">
          <div className="add-dialog-cancel" onClick={handleGenericCancel}>
            <Trans>Cancel</Trans>
          </div>
          <div className="add-dialog-confirm" onClick={handleGenericConfirm}>
            {props.confirmText ? (
              <Trans>{props.confirmText}</Trans>
            ) : (
              <Trans>Delete</Trans>
            )}
          </div>
        </div>
      </div>
    );
  }

  const plan: DeletePlan = buildDeletePlan({
    mode,
    isSelectBook,
    selectedBooks: selectedBooks || [],
    currentBookKey: currentBook?.key || "",
    isDeleteShelfBook,
    isDisableTrashBin,
    isDeleteAllBooksInTrash,
    confirmDeleteOriginal: deleteOriginal,
    confirmClearTrash,
  });
  const isCollection = collectionUtil.isCollection(currentBook?.key || "");
  const trashKeys: string[] = isDeleteAllBooksInTrash
    ? ConfigService.getAllListConfig("deletedBooks")
    : [];

  const deleteKeyFromShelf = (key: string) => {
    ConfigService.deleteFromMapConfig(shelfTitle, key, "shelfList");
    if (collectionUtil.isCollection(key)) {
      const collection = collectionUtil.getCollection(key);
      collection?.books.forEach((bookKey) => {
        ConfigService.deleteFromMapConfig(shelfTitle, bookKey, "shelfList");
      });
    }
  };

  const moveToTrash = (key: string) => {
    if (collectionUtil.isCollection(key)) {
      removeCollectionToTrash(key);
      return;
    }
    ConfigService.setListConfig(key, "deletedBooks");
    ConfigService.deleteListConfig(key, "favoriteBooks");
    collectionUtil.removeBooksFromAllCollections([key]);
  };

  const deleteBook = async (key: string, removeOriginal: boolean) => {
    if (collectionUtil.isCollection(key)) {
      collectionUtil.dissolveCollection(key);
      return;
    }
    let format = "epub";
    try {
      const fullBook = await DatabaseService.getRecord(key, "books");
      if (!fullBook) {
        return;
      }
      format = String(fullBook.format || "epub").toLowerCase();
      if (removeOriginal && isElectron && fullBook.path) {
        // Removing the original file is best-effort and never implied by a
        // stored preference; it only runs when ticked in this dialog.
        try {
          const fs = window.electronAPI.fs;
          if (fs.existsSync(fullBook.path)) {
            fs.unlinkSync(fullBook.path);
          }
        } catch (error) {
          console.error("delete original file error:", error);
        }
      }
    } catch (error) {
      console.error("load book before delete error:", error);
    }
    await DatabaseService.deleteRecord(key, "books");
    ConfigService.deleteListConfig(key, "favoriteBooks");
    ConfigService.deleteListConfig(key, "deletedBooks");
    ConfigService.deleteFromAllMapConfig(key, "shelfList");
    ConfigService.deleteListConfig(key, "recentBooks");
    ConfigService.deleteObjectConfig(key, "recordLocation");
    ConfigService.deleteObjectConfig(key, "pdfCrop");
    ConfigService.deleteObjectConfig(key, "readingTime");
    collectionUtil.removeBooksFromAllCollections([key]);
    dropTxtSyncState(key);
    try {
      await BookUtil.deleteBook(key, format);
      await CoverUtil.deleteCover(key);
      await BookUtil.deleteBook("cache-" + key, "zip");
    } catch (error) {
      console.error("delete book file error:", error);
    }
    await DatabaseService.deleteRecordsByBookKey(key, "bookmarks");
    await DatabaseService.deleteRecordsByBookKey(key, "notes");
  };

  const finish = async () => {
    if (isSearch) {
      handleSearch(false);
    }
    handleSelectedBooks([]);
    if (isSelectBook) {
      handleSelectBook(!isSelectBook);
    }
    await handleFetchBooks();
    if (useAppStore.getState().manager.books.length === 0) {
      navigate("/manager/empty");
    }
    handleFetchBookmarks();
    handleFetchNotes();
    handleDeleteDialog(false);
  };

  const handleComfirm = async () => {
    toast.loading(t("Deleting..."), { id: "delete-books" });
    try {
      if (plan.action === "remove_from_shelf") {
        plan.bookKeys.forEach(deleteKeyFromShelf);
        await handleFetchBooks();
      } else if (plan.action === "move_to_trash") {
        plan.bookKeys.forEach(moveToTrash);
        await handleFetchBooks();
      } else if (plan.action === "clear_trash") {
        for (const key of trashKeys) {
          try {
            await deleteBook(key, plan.deleteOriginalFiles);
          } catch (error) {
            console.error("delete book error:", error);
          }
        }
      } else {
        // Only the ids listed in the plan are purged; books already sitting in
        // the recycle bin are left for their own confirmation.
        for (const key of plan.bookKeys) {
          try {
            await deleteBook(key, plan.deleteOriginalFiles);
          } catch (error) {
            console.error("delete book error:", error);
          }
        }
      }
    } catch (error) {
      toast.error(
        t("Delete book error") + ": " + (error instanceof Error ? error.message : String(error)),
        { id: "delete-books" }
      );
    }
    await finish();
    toast.success(t("Deletion successful"), { id: "delete-books" });
  };

  const renderTitle = () => {
    if (plan.action === "remove_from_shelf") {
      return isCollection ? "Remove collection from shelf" : "Delete from shelf";
    }
    if (plan.action === "clear_trash") {
      return "Delete all books";
    }
    if (plan.action === "permanent") {
      return isCollection ? "Delete collection" : "Delete this book";
    }
    return isCollection ? "Delete collection" : "Move to recycle bin";
  };

  const renderDescription = () => {
    switch (plan.action) {
      case "remove_from_shelf":
        return "This action only removes the book from this shelf. The book stays in your library and the recycle bin is not affected.";
      case "clear_trash":
        return "This action will permanently delete all books in the recycle bin, together with their notes, bookmarks and digests";
      case "permanent":
        return isCollection
          ? "This action will remove this collection, and permanently delete the books inside, together with their notes, bookmarks and digests"
          : "This action will permanently delete this book, together with its notes, bookmarks and digests";
      default:
        return isCollection
          ? "This action will remove this collection, and the books inside will be moved to the recycle bin"
          : "This action will move this book and its the notes, bookmarks and highlights of this book to the recycle bin";
    }
  };

  const showOriginalOption =
    plan.action === "permanent" || plan.action === "clear_trash";

  return (
    <div className="delete-dialog-container">
      <div className="delete-dialog-title">
        <Trans>{renderTitle()}</Trans>
      </div>
      {plan.action === "clear_trash" ? null : (
        <div className="delete-dialog-book">
          <div className="delete-dialog-book-title">
            {isSelectBook ? (
              <Trans i18nKey="Total books" count={selectedBooks.length}>
                {"Total " + selectedBooks.length + " books"}
              </Trans>
            ) : (
              currentBook?.name
            )}
          </div>
        </div>
      )}

      <div className="delete-dialog-other-option" style={{ top: "100px" }}>
        <Trans>{renderDescription()}</Trans>
      </div>
      {plan.action === "clear_trash" && !confirmClearTrash ? (
        <div className="delete-dialog-other-option" style={{ top: "100px" }}>
          <Trans>
            Tick the box below to confirm clearing the recycle bin; this is not
            covered by any previous choice.
          </Trans>
        </div>
      ) : null}
      {showOriginalOption ? (
        <label
          className="delete-dialog-other-option"
          style={{ top: "132px", cursor: "pointer" }}
        >
          <input
            type="checkbox"
            checked={deleteOriginal}
            onChange={(event) => setDeleteOriginal(event.target.checked)}
            style={{ marginRight: "6px", verticalAlign: "middle" }}
          />
          <Trans>Delete the original book files as well</Trans>
        </label>
      ) : null}
      {isDeleteAllBooksInTrash ? (
        <label
          className="delete-dialog-other-option"
          style={{ top: "164px", cursor: "pointer" }}
        >
          <input
            type="checkbox"
            checked={confirmClearTrash}
            onChange={(event) => setConfirmClearTrash(event.target.checked)}
            style={{ marginRight: "6px", verticalAlign: "middle" }}
          />
          <Trans>Confirm clearing the whole recycle bin</Trans>
        </label>
      ) : null}
      <div className="add-dialog-button-container">
        <div
          className="add-dialog-cancel"
          onClick={() => {
            handleDeleteDialog(false);
          }}
        >
          <Trans>Cancel</Trans>
        </div>
        <div
          className="add-dialog-confirm"
          style={
            plan.action === "clear_trash" ||
            (isDeleteAllBooksInTrash && !confirmClearTrash)
              ? { opacity: confirmClearTrash ? 1 : 0.4 }
              : {}
          }
          onClick={() => {
            if (isDeleteAllBooksInTrash && !confirmClearTrash) {
              toast(t("Please confirm clearing the recycle bin"));
              return;
            }
            handleComfirm();
          }}
        >
          <Trans>Delete</Trans>
        </div>
      </div>
    </div>
  );
};

export default DeleteDialog;
